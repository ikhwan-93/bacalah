import Core

/// Collects flow subscriptions so a model can cancel them together on deinit or rebuild.
final class ObservationBag {
    private var handles: [CancelHandle] = []

    func add(_ handle: CancelHandle) {
        handles.append(handle)
    }

    func cancelAll() {
        handles.forEach { $0.cancel() }
        handles.removeAll()
    }

    deinit {
        handles.forEach { $0.cancel() }
    }
}
