import SwiftUI
import Firebase
import FirebaseAuth
import FirebaseMessaging
import FirebaseRemoteConfig
import UIKit
import UserNotifications
import ComposeApp

class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, MessagingDelegate {
    private let registration = PushRegistration()
    private var latestFcmToken: String?
    private var authStateHandle: AuthStateDidChangeListenerHandle?

    // Cold start: still do your setup
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UserDefaults.standard.set(["es"], forKey: "AppleLanguages")
        UserDefaults.standard.synchronize()
        FirebaseApp.configure()
        ComposeApp.AppModuleKt.doInitKoinIOS()
        UNUserNotificationCenter.current().delegate = self
        Messaging.messaging().delegate = self

        authStateHandle = Auth.auth().addStateDidChangeListener { [weak self] _, user in
            guard let self else { return }
            self.registration.sessionChanged()
            guard let token = self.latestFcmToken, user != nil else { return }
            self.registration.refresh(token: token)
        }

        NotificationCenter.default.addObserver(
            self, selector: #selector(refreshRegistration),
            name: UIApplication.didBecomeActiveNotification, object: nil
        )

        // If the app was launched by a Universal Link, iOS *may* include it here.
        // (Not always; the more reliable path is `application(:continue:)` below.)
        if let activityDict = launchOptions?[.userActivityDictionary] as? [AnyHashable: Any],
           let activities = activityDict["UIApplicationLaunchOptionsUserActivitiesKey"] as? Set<NSUserActivity>,
           let activity = activities.first,
           activity.activityType == NSUserActivityTypeBrowsingWeb,
           let url = activity.webpageURL {
            ExternalUriHandler.shared.onNewUri(uri: url.absoluteString)
        }

        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        Messaging.messaging().apnsToken = deviceToken
    }

    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        guard let fcmToken else { return }
        DispatchQueue.main.async {
            self.latestFcmToken = fcmToken
            self.registration.refresh(token: fcmToken)
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .sound, .badge])
    }

    // Warm/cold path for Universal Links (most reliable entry point)
    func application(_ application: UIApplication,
                     continue userActivity: NSUserActivity,
                     restorationHandler: @escaping ([UIUserActivityRestoring]?) -> Void) -> Bool {
        guard userActivity.activityType == NSUserActivityTypeBrowsingWeb,
              let url = userActivity.webpageURL else { return false }

        ExternalUriHandler.shared.onNewUri(uri: url.absoluteString)
        return true
    }

    // (Optional) Fallback if you also support a custom URL scheme like ventago://...
    func application(_ app: UIApplication,
                     open url: URL,
                     options: [UIApplication.OpenURLOptionsKey : Any] = [:]) -> Bool {
        ExternalUriHandler.shared.onNewUri(uri: url.absoluteString)
        return true
    }

    @objc private func refreshRegistration() {
        if let token = latestFcmToken {
            registration.refresh(token: token)
        }
    }
}


@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
