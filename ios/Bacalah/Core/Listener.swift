import Foundation
import Core

/// Delivers a flow value to `handler` on the main thread.
///
/// Bridge payloads and the listener that fits each one:
/// - Bridge classes (`IosProgressState`, `IosDirectionState`, `ContentPolicy`, `IosManga`, …):
///   `Listener<IosProgressState> { state in ... }`
/// - Lists of bridge objects (`[IosManga]`, `[IosContinue]`, `[IosChapterRow]`, `[IosLibraryEntry]`,
///   `[IosDownload]`, `[IosPreferredGroup]`):
///   `ArrayListener<IosContinue> { items in ... }`
/// - Booleans (`libraryContains`, `showAdultContent`, `dataSaver`):
///   `FlowListeners.bool { isOn in ... }`
/// - Strings (`language`):
///   `FlowListeners.string { code in ... }`
/// - Anything else: `RawListener { value in ... }`
class Listener<T: AnyObject>: NSObject, IosListener {
    private let handler: (T) -> Void

    init(_ handler: @escaping (T) -> Void) {
        self.handler = handler
    }

    func onValue(value: Any?) {
        guard let typed = value as? T else { return }
        if Thread.isMainThread {
            handler(typed)
        } else {
            DispatchQueue.main.async { [handler] in handler(typed) }
        }
    }
}

/// Receives any raw Kotlin bridge value (`NSArray`, `NSNumber`/`KotlinBoolean`, `String`, bridge class) on the main
/// thread.
class RawListener: NSObject, IosListener {
    private let handler: (Any?) -> Void

    init(_ handler: @escaping (Any?) -> Void) {
        self.handler = handler
    }

    func onValue(value: Any?) {
        if Thread.isMainThread {
            handler(value)
        } else {
            DispatchQueue.main.async { [handler] in handler(value) }
        }
    }
}

/// Listener for Kotlin `List<T>` flows. The payload crosses as `NSArray`; elements are kept when they cast to `T`.
final class ArrayListener<T: AnyObject>: RawListener {
    convenience init(_ handler: @escaping ([T]) -> Void) {
        self.init { value in
            if let items = value as? [T] {
                handler(items)
            } else if let array = value as? NSArray {
                handler(array.compactMap { $0 as? T })
            }
        }
    }
}

/// Convenience factories for the primitive flows.
enum FlowListeners {
    /// Booleans cross as `KotlinBoolean`/`NSNumber`.
    static func bool(_ handler: @escaping (Bool) -> Void) -> RawListener {
        RawListener { value in
            if let number = value as? NSNumber {
                handler(number.boolValue)
            } else if let flag = value as? Bool {
                handler(flag)
            }
        }
    }

    /// Strings cross as `NSString`/`String`.
    static func string(_ handler: @escaping (String) -> Void) -> RawListener {
        RawListener { value in
            if let text = value as? String {
                handler(text)
            }
        }
    }
}
