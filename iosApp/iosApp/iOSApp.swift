import SwiftUI
import UIKit
import UserNotifications
import Shared
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif
#if canImport(FirebaseCore)
import FirebaseCore
#endif
#if canImport(FirebaseMessaging)
import FirebaseMessaging
#endif

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        configureFirebaseIfAvailable()
        configureGoogleSignInBridge()
        return true
    }

    func application(
        _ app: UIApplication,
        open url: URL,
        options: [UIApplication.OpenURLOptionsKey: Any] = [:]
    ) -> Bool {
        #if canImport(GoogleSignIn)
        if GIDSignIn.sharedInstance.handle(url) {
            return true
        }
        #endif
        DeepLinkManager.shared.setPendingInviteCode(rawUriOrCode: url.absoluteString)
        return true
    }

    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        #if canImport(FirebaseMessaging)
        Messaging.messaging().apnsToken = deviceToken
        #endif
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        print("FAIRSPLIT_FCM_IOS: Failed to register for remote notifications: \(error.localizedDescription)")
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .badge, .sound])
    }

    private func configureFirebaseIfAvailable() {
        #if canImport(FirebaseCore)
        if FirebaseApp.app() == nil {
            FirebaseApp.configure()
        }
        #endif

        #if canImport(FirebaseMessaging)
        Messaging.messaging().delegate = self
        #endif

        let center = UNUserNotificationCenter.current()
        center.delegate = self
        center.requestAuthorization(options: [.alert, .badge, .sound]) { granted, error in
            if let error = error {
                print("FAIRSPLIT_FCM_IOS: Notification permission error: \(error.localizedDescription)")
            } else {
                print("FAIRSPLIT_FCM_IOS: Notification permission granted=\(granted)")
            }
            DispatchQueue.main.async {
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
    }

    private func configureGoogleSignInBridge() {
        IosGoogleSignInBridge.shared.onSignInRequested = { completion in
            DispatchQueue.main.async {
                #if canImport(GoogleSignIn)
                guard let clientId = Self.resolveGoogleClientId() else {
                    completion(nil, nil, nil, nil, "Missing GIDClientID in Info.plist or GoogleService-Info.plist")
                    return
                }
                if GIDSignIn.sharedInstance.configuration == nil {
                    GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientId)
                }

                guard let rootVC = Self.topViewController() else {
                    completion(nil, nil, nil, nil, "Unable to locate root view controller for Google Sign-In")
                    return
                }

                GIDSignIn.sharedInstance.signIn(withPresenting: rootVC) { result, error in
                    if let nsError = error as NSError? {
                        if nsError.domain == kGIDSignInErrorDomain,
                           nsError.code == GIDSignInError.canceled.rawValue {
                            completion(nil, nil, nil, nil, "Google Sign-In cancelled")
                        } else {
                            completion(nil, nil, nil, nil, nsError.localizedDescription)
                        }
                        return
                    }

                    guard let user = result?.user,
                          let idToken = user.idToken?.tokenString else {
                        completion(nil, nil, nil, nil, "Google Sign-In failed to return an ID token")
                        return
                    }

                    let email = user.profile?.email
                    let displayName = user.profile?.name
                    let photoUrl = user.profile?.imageURL(withDimension: 256)?.absoluteString
                    completion(idToken, email, displayName, photoUrl, nil)
                }
                #else
                completion(nil, nil, nil, nil, "GoogleSignIn SPM package not linked in Xcode yet")
                #endif
            }
        }

        IosGoogleSignInBridge.shared.onSignOutRequested = {
            #if canImport(GoogleSignIn)
            GIDSignIn.sharedInstance.signOut()
            #endif
        }
    }

    private static func resolveGoogleClientId() -> String? {
        if let infoClientId = Bundle.main.object(forInfoDictionaryKey: "GIDClientID") as? String,
           !infoClientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return infoClientId.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if let plistPath = Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist"),
           let dict = NSDictionary(contentsOfFile: plistPath),
           let plistClientId = dict["CLIENT_ID"] as? String,
           !plistClientId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return plistClientId.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return nil
    }

    private static func topViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let keyWindow = scenes
            .flatMap { $0.windows }
            .first(where: { $0.isKeyWindow })
            ?? scenes.first?.windows.first
        var top = keyWindow?.rootViewController
        while let presented = top?.presentedViewController {
            top = presented
        }
        return top
    }
}

#if canImport(FirebaseMessaging)
extension AppDelegate: MessagingDelegate {
    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        guard let token = fcmToken, !token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return
        }
        IosFcmSyncHelper.shared.uploadTokenIfAuthenticated(token: token)
    }
}
#endif

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
