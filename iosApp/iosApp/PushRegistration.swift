import ComposeApp
import CryptoKit
import FirebaseAuth
import FirebaseFirestore
import Foundation
import UserNotifications

/// The queue is only accessed on the main thread, outside Firestore transactions.
final class PushRegistration {
    private let queue = PushWriteQueue()
    private var nowMillis: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }

    func sessionChanged() {
        queue.sessionChanged()
    }

    func refresh(token: String) {
        guard !token.isEmpty, let uid = Auth.auth().currentUser?.uid else { return }
        let sequence = queue.beginObservation()
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let enabled = [.authorized, .provisional, .ephemeral].contains(settings.authorizationStatus)
            DispatchQueue.main.async {
                guard Auth.auth().currentUser?.uid == uid else { return }
                if let write = self.queue.offer(sequence: sequence, uid: uid, token: token,
                                                enabled: enabled, nowMillis: self.nowMillis) {
                    self.register(write)
                }
            }
        }
    }

    private func register(_ write: PushWrite) {
        let uid = write.uid
        let token = write.token
        let key = SHA256.hash(data: Data(token.utf8)).map { String(format: "%02x", $0) }.joined()
        let db = Firestore.firestore()
        let ref = db.collection("device_tokens").document(uid)
        let registration = FieldValue.arrayUnion([token])
        let activity: [String: Any] = [
            "platform": "ios",
            "appVersion": Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "",
            "notificationsEnabled": write.enabled,
            "lastSeenAt": FieldValue.serverTimestamp()
        ]
        db.runTransaction({ transaction, errorPointer -> Any? in
            do {
                let document = try transaction.getDocument(ref)
                guard Auth.auth().currentUser?.uid == uid else { return false }
                var metadata = activity
                if !(document.get("tokenMetadata.\(key).createdAt") is Timestamp) {
                    metadata["createdAt"] = FieldValue.serverTimestamp()
                }
                transaction.setData([
                    "tokens": registration,
                    "tokenMetadata": [key: metadata]
                ], forDocument: ref, merge: true)
                return true
            } catch {
                errorPointer?.pointee = error as NSError
                return nil
            }
        }) { result, error in
            DispatchQueue.main.async {
                if error == nil || !self.canWrite(write) {
                    self.finish(write, saved: error == nil && result as? Bool == true)
                    return
                }
                // Server reads can fail. Keep the slot through both merge attempts.
                ref.setData(["tokens": registration, "tokenMetadata": [key: activity]], merge: true) { error in
                    DispatchQueue.main.async {
                        if error == nil || !self.canWrite(write) {
                            self.finish(write, saved: error == nil)
                            return
                        }
                        ref.setData(["tokens": registration], merge: true) { _ in
                            DispatchQueue.main.async { self.finish(write, saved: false) }
                        }
                    }
                }
            }
        }
    }

    private func canWrite(_ write: PushWrite) -> Bool {
        queue.isCurrent(write: write) && Auth.auth().currentUser?.uid == write.uid
    }

    private func finish(_ write: PushWrite, saved: Bool) {
        if let next = queue.finish(write: write, metadataSaved: saved && canWrite(write), nowMillis: nowMillis) {
            register(next)
        }
    }
}
