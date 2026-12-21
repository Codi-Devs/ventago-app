import CryptoKit
import FirebaseAuth
import FirebaseFirestore
import Foundation
import UserNotifications

/// Coalesces auth, foreground and token callbacks. Only the main queue mutates this state.
final class PushRegistration {
    private struct Registration: Equatable {
        let uid: String
        let key: String
        let enabled: Bool
    }

    private var last: Registration?
    private var lastWrite: TimeInterval = 0

    func refresh(token: String) {
        guard !token.isEmpty, let uid = Auth.auth().currentUser?.uid else { return }
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let enabled = [.authorized, .provisional, .ephemeral].contains(settings.authorizationStatus)
            DispatchQueue.main.async {
                self.register(token: token, uid: uid, enabled: enabled)
            }
        }
    }

    private func register(token: String, uid: String, enabled: Bool) {
        guard Auth.auth().currentUser?.uid == uid else { return }
        let key = SHA256.hash(data: Data(token.utf8)).map { String(format: "%02x", $0) }.joined()
        let current = Registration(uid: uid, key: key, enabled: enabled)
        let now = ProcessInfo.processInfo.systemUptime
        if last == current && now - lastWrite < 6 * 60 * 60 { return }
        last = current
        lastWrite = now

        let db = Firestore.firestore()
        let ref = db.collection("device_tokens").document(uid)
        let registration = FieldValue.arrayUnion([token])
        let activity: [String: Any] = [
            "platform": "ios",
            "appVersion": Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "",
            "notificationsEnabled": enabled,
            "lastSeenAt": FieldValue.serverTimestamp()
        ]
        db.runTransaction({ transaction, errorPointer -> Any? in
            do {
                let document = try transaction.getDocument(ref)
                guard Auth.auth().currentUser?.uid == uid else { return nil }
                var metadata = activity
                if !(document.get("tokenMetadata.\(key).createdAt") is Timestamp) {
                    metadata["createdAt"] = FieldValue.serverTimestamp()
                }
                transaction.setData([
                    "tokens": registration,
                    "tokenMetadata": [key: metadata]
                ], forDocument: ref, merge: true)
            } catch {
                errorPointer?.pointee = error as NSError
            }
            return nil
        }) { _, error in
            guard error != nil else { return }
            DispatchQueue.main.async {
                if self.last == current { self.last = nil }
                // Retain the offline registration path when the server read is unavailable.
                if Auth.auth().currentUser?.uid == uid {
                    ref.setData([
                        "tokens": registration,
                        "tokenMetadata": [key: activity]
                    ], merge: true) { error in
                        if error != nil, Auth.auth().currentUser?.uid == uid {
                            ref.setData(["tokens": registration], merge: true)
                        }
                    }
                }
            }
        }
    }
}
