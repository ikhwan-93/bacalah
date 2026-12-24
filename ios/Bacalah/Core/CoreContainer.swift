import Foundation
import Core

final class CoreContainer: ObservableObject {
    let container: AppContainer = IosApp.shared.createContainer()
    let api: IosApi

    init() {
        api = IosApp.shared.api(container: container)
    }

    deinit {
        container.close()
    }
}
