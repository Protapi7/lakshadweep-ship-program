import Foundation
import UserNotifications
import BackgroundTasks

/// Notification options (new alerts, booking-opening reminders) for the iPhone app.
final class NotificationManager: NSObject, ObservableObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationManager()
    static let refreshTaskId = "com.lakshadweep.shipprogram.refresh"

    private let rawURL = "https://raw.githubusercontent.com/Protapi7/lakshadweep-ship-program/main/docs/data/schedule.json"
    private let pagesURL = "https://protapi7.github.io/lakshadweep-ship-program/data/schedule.json"
    private let defaults = UserDefaults.standard

    @Published var enabled: Bool { didSet { defaults.set(enabled, forKey: "notif.enabled") } }
    @Published var newAlerts: Bool { didSet { defaults.set(newAlerts, forKey: "notif.newAlerts") } }
    @Published var bookingOpens: Bool { didSet { defaults.set(bookingOpens, forKey: "notif.bookingOpens") } }
    @Published var leadMinutes: Int { didSet { defaults.set(leadMinutes, forKey: "notif.lead") } }
    /// Vessels to watch for booking times. Empty means all vessels.
    @Published var vessels: Set<String> { didSet { defaults.set(Array(vessels), forKey: "notif.vessels") } }
    @Published var knownVessels: [String] { didSet { defaults.set(knownVessels, forKey: "notif.known") } }

    private var seenAlerts: [String] {
        get { defaults.stringArray(forKey: "notif.seen") ?? [] }
        set { defaults.set(Array(newValue.suffix(300)), forKey: "notif.seen") }
    }
    private var baselined: Bool {
        get { defaults.bool(forKey: "notif.baselined") }
        set { defaults.set(newValue, forKey: "notif.baselined") }
    }

    private override init() {
        enabled = defaults.bool(forKey: "notif.enabled")
        newAlerts = defaults.object(forKey: "notif.newAlerts") as? Bool ?? true
        bookingOpens = defaults.object(forKey: "notif.bookingOpens") as? Bool ?? true
        leadMinutes = defaults.object(forKey: "notif.lead") as? Int ?? 10
        vessels = Set(defaults.stringArray(forKey: "notif.vessels") ?? [])
        knownVessels = defaults.stringArray(forKey: "notif.known") ?? [
            "MV Corals", "MV Arabian Sea", "MV Lakshadweep Sea", "MV Lagoons", "HSC Valiyapani", "HSC Parali",
            "HSC Cheriyapani", "HSC Black Marlin", "HSC Blue Marlin", "HSC Skip Jack"
        ]
        super.init()
        UNUserNotificationCenter.current().delegate = self
    }

    // Show banners even while the app is open.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound])
    }

    // MARK: - Setup

    func requestPermission() async -> Bool {
        do {
            return try await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
        } catch {
            return false
        }
    }

    /// Called after the user changes options.
    func applyChanges() async {
        if enabled && (newAlerts || bookingOpens) {
            _ = await requestPermission()
            scheduleBackgroundRefresh()
            await refresh()
        } else {
            removePendingReleases()
        }
    }

    func sendTest() async {
        _ = await requestPermission()
        post(id: "test-\(Date().timeIntervalSince1970)", title: "Test notification", body: "Notifications are working.", after: 1)
    }

    // MARK: - Background refresh

    func scheduleBackgroundRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: NotificationManager.refreshTaskId)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }

    func handleBackgroundRefresh(_ task: BGAppRefreshTask) {
        scheduleBackgroundRefresh()
        let work = Task {
            await refresh()
            task.setTaskCompleted(success: true)
        }
        task.expirationHandler = { work.cancel() }
    }

    // MARK: - Checking the schedule data

    func refresh() async {
        guard enabled else { return }
        guard let root = await fetchRoot() else { return }
        if let ships = root["ships"] as? [String: Any] {
            let names = ships.keys.sorted()
            await MainActor.run { self.knownVessels = names }
        }
        handleAlerts(root)
        handleReleases(root)
    }

    private func fetchRoot() async -> [String: Any]? {
        for base in [rawURL, pagesURL] {
            let ts = Int64(Date().timeIntervalSince1970 * 1000)
            guard let url = URL(string: "\(base)?t=\(ts)") else { continue }
            var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalAndRemoteCacheData, timeoutInterval: 20)
            request.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
            if let (data, response) = try? await URLSession.shared.data(for: request),
               let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode),
               let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
                return obj
            }
        }
        return nil
    }

    private func handleAlerts(_ root: [String: Any]) {
        guard let list = root["alerts"] as? [[String: Any]] else { return }
        var all: [(id: String, title: String, text: String)] = []
        for a in list {
            guard let id = a["id"] as? String, !id.isEmpty else { continue }
            all.append((id, a["title"] as? String ?? "", a["text"] as? String ?? ""))
        }
        let seen = Set(seenAlerts)
        let fresh = all.filter { !seen.contains($0.id) }
        // First check only records existing alerts so old ones do not flood the phone.
        if baselined && newAlerts && !fresh.isEmpty {
            if fresh.count <= 3 {
                for a in fresh {
                    let firstLine = a.text.components(separatedBy: "\n").first ?? ""
                    post(id: "alert-\(a.id)", title: a.title.isEmpty ? "New alert" : a.title, body: firstLine, after: 1)
                }
            } else {
                let titles = fresh.prefix(4).map { $0.title }.joined(separator: "\n")
                post(id: "alert-summary-\(Date().timeIntervalSince1970)", title: "\(fresh.count) new alerts", body: titles, after: 1)
            }
        }
        seenAlerts = seenAlerts + all.map { $0.id }.filter { !seen.contains($0) }
        baselined = true
    }

    private func handleReleases(_ root: [String: Any]) {
        removePendingReleases()
        guard bookingOpens, let ships = root["ships"] as? [String: Any] else { return }

        let ist = TimeZone(identifier: "Asia/Kolkata") ?? TimeZone.current
        let parser = DateFormatter()
        parser.locale = Locale(identifier: "en_US_POSIX")
        parser.timeZone = ist
        parser.dateFormat = "yyyy-MM-dd HH:mm"
        let dayFormat = DateFormatter()
        dayFormat.locale = Locale(identifier: "en_US_POSIX")
        dayFormat.timeZone = ist
        dayFormat.dateFormat = "yyyy-MM-dd"
        let shortDay = DateFormatter()
        shortDay.locale = Locale(identifier: "en_US_POSIX")
        shortDay.timeZone = ist
        shortDay.dateFormat = "d MMM"
        let timeFormat = DateFormatter()
        timeFormat.locale = Locale(identifier: "en_US_POSIX")
        timeFormat.timeZone = ist
        timeFormat.dateFormat = "HH:mm"

        let now = Date()
        var items: [(key: String, fire: Date, title: String, body: String)] = []
        var seenKeys = Set<String>()

        for (name, value) in ships {
            if !vessels.isEmpty && !vessels.contains(name) { continue }
            guard let ship = value as? [String: Any], let days = ship["days"] as? [String: Any] else { continue }
            for (date, stopsValue) in days {
                guard let stops = stopsValue as? [[String: Any]] else { continue }
                var ports: [String] = []
                for s in stops {
                    if let p = s["p"] as? String, !p.isEmpty, p != "CANCELLED", p != "STANDBY", p != "LAY UP", !ports.contains(p) {
                        ports.append(p)
                    }
                }
                for s in stops {
                    guard let r = s["r"] as? String, !r.isEmpty, let opens = parser.date(from: r) else { continue }
                    if opens <= now || opens > now.addingTimeInterval(14 * 86400) { continue }
                    let key = "release-\(name)|\(date)|\(r)"
                    if seenKeys.contains(key) { continue }
                    seenKeys.insert(key)
                    var fire = opens.addingTimeInterval(-Double(leadMinutes) * 60)
                    if fire < now.addingTimeInterval(5) { fire = now.addingTimeInterval(5) }
                    let sail = dayFormat.date(from: date).map { shortDay.string(from: $0) } ?? date
                    let time = timeFormat.string(from: opens)
                    let whenText = leadMinutes > 0 ? "Booking opens at \(time) (in \(leadMinutes) min)" : "Booking opens now (\(time))"
                    var body = "\(whenText)\nSailing: \(sail)"
                    if !ports.isEmpty { body += " · " + ports.joined(separator: " → ") }
                    items.append((key, fire, "Booking opens: \(name)", body))
                }
            }
        }
        // iOS allows about 64 pending notifications: keep the nearest ones.
        for item in items.sorted(by: { $0.fire < $1.fire }).prefix(40) {
            let content = UNMutableNotificationContent()
            content.title = item.title
            content.body = item.body
            content.sound = .default
            let cal = Calendar(identifier: .gregorian)
            let comps = cal.dateComponents(in: TimeZone.current, from: item.fire)
            var trigger = DateComponents()
            trigger.year = comps.year
            trigger.month = comps.month
            trigger.day = comps.day
            trigger.hour = comps.hour
            trigger.minute = comps.minute
            trigger.second = comps.second
            let request = UNNotificationRequest(
                identifier: item.key,
                content: content,
                trigger: UNCalendarNotificationTrigger(dateMatching: trigger, repeats: false)
            )
            UNUserNotificationCenter.current().add(request)
        }
    }

    private func removePendingReleases() {
        let center = UNUserNotificationCenter.current()
        center.getPendingNotificationRequests { requests in
            let ids = requests.map { $0.identifier }.filter { $0.hasPrefix("release-") }
            center.removePendingNotificationRequests(withIdentifiers: ids)
        }
    }

    private func post(id: String, title: String, body: String, after seconds: TimeInterval) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let request = UNNotificationRequest(
            identifier: id,
            content: content,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: max(1, seconds), repeats: false)
        )
        UNUserNotificationCenter.current().add(request)
    }
}
