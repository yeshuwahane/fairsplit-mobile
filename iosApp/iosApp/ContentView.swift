import UIKit
import SwiftUI
import Shared
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Self.Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
            .onOpenURL { url in
                #if canImport(GoogleSignIn)
                if GIDSignIn.sharedInstance.handle(url) {
                    return
                }
                #endif
                DeepLinkManager.shared.setPendingInviteCode(rawUriOrCode: url.absoluteString)
            }
    }
}
