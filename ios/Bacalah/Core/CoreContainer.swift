import Foundation
import Core

final class CoreContainer: ObservableObject {
    let container: AppContainer = IosApp.shared.createContainer()

    deinit {
        container.close()
    }
}
