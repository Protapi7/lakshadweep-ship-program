import Foundation

struct OnlineScheduleResult {
    let updatedIso: String
    let bookingUrl: String
    let programs: [ShipProgram]
}

enum OnlineScheduleService {
    static let webAppURL = URL(string: "https://protapi7.github.io/lakshadweep-ship-program/")!
    static let scheduleBaseURL = "https://protapi7.github.io/lakshadweep-ship-program/data/schedule.json"
    static let onlineSourceTag = "Online"

    private struct StopEntry: Decodable {
        let p: String
        let a: String?
        let d: String?
        let n: String?
        let r: String?
    }

    private struct ShipPayload: Decodable {
        let kind: String?
        let days: [String: [StopEntry]]

        private enum CodingKeys: String, CodingKey {
            case kind, days
        }

        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            kind = try c.decodeIfPresent(String.self, forKey: .kind)
            var parsedDays: [String: [StopEntry]] = [:]
            if let rawDays = try c.decodeIfPresent([String: AnyCodableStops].self, forKey: .days) {
                for (k, v) in rawDays {
                    parsedDays[k] = v.stops
                }
            }
            days = parsedDays
        }
    }

    private struct AnyCodableStops: Decodable {
        let stops: [StopEntry]
        init(from decoder: Decoder) throws {
            let container = try decoder.singleValueContainer()
            if let arr = try? container.decode([StopEntry].self) {
                stops = arr
            } else {
                stops = []
            }
        }
    }

    private struct LivePayload: Decodable {
        let s: String?
    }

    private struct SchedulePayload: Decodable {
        let live: [String: LivePayload]?
        let ships: [String: ShipPayload]?
        let updated: String?
        let bookingUrl: String?
    }

    private struct DatedStop {
        let date: String
        let stop: StopEntry
    }

    private struct MutableVoyage {
        var originPort: String
        var departureDateTime: String
        var legs: [DatedStop] = []
        var arrivalDateTime: String = ""
        var releaseDateTime: String = ""
        var closed: Bool = false
        var hasNcc: Bool = false
        var additional: Bool = false
    }

    static let rawScheduleURL = "https://raw.githubusercontent.com/Protapi7/lakshadweep-ship-program/main/docs/data/schedule.json"

    static func fetchLatestSchedule() async throws -> OnlineScheduleResult {
        // Newest data comes straight from GitHub; the website copy is the fallback.
        do {
            return try await fetchSchedule(from: rawScheduleURL)
        } catch {
            return try await fetchSchedule(from: scheduleBaseURL)
        }
    }

    private static func fetchSchedule(from baseURL: String) async throws -> OnlineScheduleResult {
        let ts = Int64(Date().timeIntervalSince1970 * 1000)
        guard let url = URL(string: "\(baseURL)?t=\(ts)") else {
            throw URLError(.badURL)
        }
        var request = URLRequest(
            url: url,
            cachePolicy: .reloadIgnoringLocalAndRemoteCacheData,
            timeoutInterval: 20
        )
        request.setValue("no-cache, no-store, must-revalidate", forHTTPHeaderField: "Cache-Control")
        request.setValue("no-cache", forHTTPHeaderField: "Pragma")
        request.setValue("application/json", forHTTPHeaderField: "Accept")

        let config = URLSessionConfiguration.ephemeral
        config.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        config.urlCache = nil
        let session = URLSession(configuration: config)
        let (data, response) = try await session.data(for: request)
        if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            throw NSError(
                domain: "OnlineScheduleService",
                code: http.statusCode,
                userInfo: [NSLocalizedDescriptionKey: "Server returned HTTP \(http.statusCode)"]
            )
        }
        return try parseScheduleData(data)
    }

    static func parseScheduleData(_ data: Data) throws -> OnlineScheduleResult {
        let payload = try JSONDecoder().decode(SchedulePayload.self, from: data)
        let updatedIso = payload.updated ?? ""
        let bookingUrl = (payload.bookingUrl ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let ships = payload.ships ?? [:]

        let now = Date()
        let todayStr = DateHelper.formatDateOnly(now)
        var programs: [ShipProgram] = []

        for shipName in ships.keys.sorted() {
            guard let shipData = ships[shipName] else { continue }
            let kind = (shipData.kind ?? "").isEmpty
                ? (shipName.uppercased().hasPrefix("HSC") ? "hsc" : "ship")
                : (shipData.kind ?? "ship")

            if kind.caseInsensitiveCompare("hsc") == .orderedSame {
                programs.append(contentsOf: parseHscVessel(
                    shipName: shipName,
                    days: shipData.days,
                    bookingUrl: bookingUrl,
                    todayStr: todayStr
                ))
            } else {
                programs.append(contentsOf: parseShipVessel(
                    shipName: shipName,
                    days: shipData.days,
                    bookingUrl: bookingUrl,
                    now: now,
                    todayStr: todayStr
                ))
            }
        }

        // live position (unofficial) goes on each vessel's next voyage
        for (name, info) in payload.live ?? [:] {
            guard let text = info.s, !text.isEmpty else { continue }
            let next = programs.indices
                .filter { programs[$0].shipName == name && programs[$0].status != ProgramStatus.completed.rawValue }
                .min { programs[$0].departureDate < programs[$1].departureDate }
            if let i = next {
                programs[i].notes = "Live (Telegram, unofficial): \(text) • \(programs[i].notes)"
            }
        }

        return OnlineScheduleResult(
            updatedIso: updatedIso,
            bookingUrl: bookingUrl,
            programs: programs
        )
    }

    private static func parseShipVessel(
        shipName: String,
        days: [String: [StopEntry]],
        bookingUrl: String,
        now: Date,
        todayStr: String
    ) -> [ShipProgram] {
        var voyages: [MutableVoyage] = []
        var current: MutableVoyage?

        for date in days.keys.sorted() {
            let stops = days[date] ?? []
            for stop in stops {
                let upperPort = stop.p.uppercased()
                if upperPort == "LAY UP" || upperPort == "CANCELLED" || upperPort == "STANDBY" {
                    continue
                }
                if stop.p.caseInsensitiveCompare("Kochi") == .orderedSame {
                    if let arr = stop.a, !arr.isEmpty, var active = current {
                        active.arrivalDateTime = "\(date) \(arr)".trimmingCharacters(in: .whitespaces)
                        active.closed = true
                        if stop.n == "NCC" { active.hasNcc = true }
                        if active.releaseDateTime.isEmpty, let r = stop.r, !r.isEmpty {
                            active.releaseDateTime = r
                        }
                        voyages.append(active)
                        current = nil
                    }
                    let additionalSailing = (stop.d ?? "").isEmpty
                        && (stop.n ?? "").localizedCaseInsensitiveContains("Additional")
                    if !(stop.d ?? "").isEmpty || additionalSailing {
                        let dep = stop.d ?? ""
                        if let unclosed = current {
                            voyages.append(unclosed)
                        }
                        current = MutableVoyage(
                            originPort: "Kochi",
                            departureDateTime: "\(date) \(dep)".trimmingCharacters(in: .whitespaces),
                            releaseDateTime: stop.r ?? "",
                            hasNcc: stop.n == "NCC",
                            additional: additionalSailing
                        )
                    }
                } else {
                    if var active = current {
                        active.legs.append(DatedStop(date: date, stop: stop))
                        if stop.n == "NCC" { active.hasNcc = true }
                        if active.releaseDateTime.isEmpty, let r = stop.r, !r.isEmpty {
                            active.releaseDateTime = r
                        }
                        current = active
                    } else if (stop.d?.isEmpty == false) || (stop.a?.isEmpty == false) {
                        let depTime = stop.d ?? stop.a ?? ""
                        current = MutableVoyage(
                            originPort: stop.p,
                            departureDateTime: "\(date) \(depTime)".trimmingCharacters(in: .whitespaces),
                            releaseDateTime: stop.r ?? "",
                            hasNcc: stop.n == "NCC"
                        )
                    }
                }
            }
        }
        if let trailing = current {
            voyages.append(trailing)
        }

        return voyages.map { v in
            var routeParts = [v.originPort]
            for leg in v.legs {
                if routeParts.last?.caseInsensitiveCompare(leg.stop.p) != .orderedSame {
                    routeParts.append(leg.stop.p)
                }
            }
            if v.closed, routeParts.last?.caseInsensitiveCompare("Kochi") != .orderedSame {
                routeParts.append("Kochi")
            }

            let legDetails = v.legs.map { leg -> String in
                let shortDate = formatShortDate(leg.date)
                let timeStr = formatTimeSpan(arr: leg.stop.a, dep: leg.stop.d)
                let nccTag = leg.stop.n == "NCC" ? " (NCC)" : ""
                if !timeStr.isEmpty {
                    return "\(leg.stop.p) \(shortDate) (\(timeStr))\(nccTag)"
                }
                return "\(leg.stop.p) \(shortDate)\(nccTag)"
            }.joined(separator: " • ")

            var noteParts: [String] = []
            if v.additional { noteParts.append("Additional sailing - departure time to be announced") }
            if !legDetails.isEmpty { noteParts.append(legDetails) }
            if v.hasNcc && !legDetails.contains("(NCC)") { noteParts.append("NCC") }
            if !bookingUrl.isEmpty { noteParts.append("Book: \(bookingUrl)") }

            let status = computeShipStatus(
                departure: v.departureDateTime,
                arrival: v.arrivalDateTime,
                release: v.releaseDateTime,
                now: now,
                todayStr: todayStr
            )

            return ShipProgram(
                shipName: shipName,
                voyageNumber: "",
                originPort: v.originPort,
                route: routeParts.joined(separator: " → "),
                departureDate: v.departureDateTime,
                arrivalDate: v.arrivalDateTime,
                releaseDate: v.releaseDateTime,
                status: status,
                classes: "1st Class, 2nd Class, Bunk",
                notes: noteParts.joined(separator: " • "),
                sourcePdfName: onlineSourceTag
            )
        }
    }

    private static func parseHscVessel(
        shipName: String,
        days: [String: [StopEntry]],
        bookingUrl: String,
        todayStr: String
    ) -> [ShipProgram] {
        var result: [ShipProgram] = []

        for date in days.keys.sorted() {
            let dayStops = days[date] ?? []
            let cancelStop = dayStops.first { $0.p.caseInsensitiveCompare("CANCELLED") == .orderedSame }
            let stops = dayStops.filter {
                let u = $0.p.uppercased()
                return u != "LAY UP" && u != "CANCELLED" && u != "STANDBY"
            }
            if stops.isEmpty { continue }
            if stops.count == 1, (stops[0].a ?? "").isEmpty, (stops[0].d ?? "").isEmpty {
                continue
            }

            let first = stops[0]
            let last = stops[stops.count - 1]
            let depTime = first.d ?? first.a ?? ""
            let arrTime = stops.count > 1 ? (last.a ?? last.d ?? "") : ""
            let depDateTime = "\(date) \(depTime)".trimmingCharacters(in: .whitespaces)
            let arrDateTime = arrTime.isEmpty ? date : "\(date) \(arrTime)".trimmingCharacters(in: .whitespaces)

            let legDetails = stops.map { s -> String in
                let t = formatTimeSpan(arr: s.a, dep: s.d)
                return t.isEmpty ? s.p : "\(s.p) (\(t))"
            }.joined(separator: " • ")

            var noteParts = [legDetails]
            if let c = cancelStop { noteParts.insert("CANCELLED" + (c.n.map { " - \($0)" } ?? ""), at: 0) }
            if !bookingUrl.isEmpty { noteParts.append("Book: \(bookingUrl)") }

            let releaseDate = stops.compactMap { $0.r }.first { !$0.isEmpty } ?? ""
            let releaseDt = releaseDate.isEmpty ? nil : DateHelper.parseDateTime(releaseDate)
            let now = Date()

            let status: String
            if cancelStop != nil {
                status = ProgramStatus.cancelled.rawValue
            } else if date < todayStr {
                status = ProgramStatus.completed.rawValue
            } else if let rel = releaseDt, rel > now {
                status = ProgramStatus.releasingSoon.rawValue
            } else if date == todayStr {
                status = ProgramStatus.sailing.rawValue
            } else if releaseDt != nil {
                status = ProgramStatus.bookingOpen.rawValue
            } else {
                status = ProgramStatus.scheduled.rawValue
            }

            result.append(ShipProgram(
                shipName: shipName,
                voyageNumber: "",
                originPort: first.p,
                route: stops.map { $0.p }.joined(separator: " → "),
                departureDate: depDateTime,
                arrivalDate: arrDateTime,
                releaseDate: releaseDate,
                status: status,
                classes: "HSC Passenger",
                notes: noteParts.joined(separator: " • "),
                sourcePdfName: onlineSourceTag
            ))
        }

        return result
    }

    private static func computeShipStatus(
        departure: String,
        arrival: String,
        release: String,
        now: Date,
        todayStr: String
    ) -> String {
        let arrDate = arrival.isEmpty ? nil : DateHelper.parseDateTime(arrival)
        let depDate = departure.isEmpty ? nil : DateHelper.parseDateTime(departure)
        let relDate = release.isEmpty ? nil : DateHelper.parseDateTime(release)
        if let arr = arrDate, arr < now {
            return ProgramStatus.completed.rawValue
        }
        if let rel = relDate, rel > now {
            return ProgramStatus.releasingSoon.rawValue
        }
        if let dep = depDate, dep <= now {
            if arrDate == nil {
                let depDay = String(departure.prefix(10))
                if !depDay.isEmpty && depDay < todayStr {
                    return ProgramStatus.completed.rawValue
                }
            }
            return ProgramStatus.sailing.rawValue
        }
        if relDate != nil {
            return ProgramStatus.bookingOpen.rawValue
        }
        return ProgramStatus.scheduled.rawValue
    }

    private static func formatShortDate(_ isoDate: String) -> String {
        let inFmt = DateFormatter()
        inFmt.locale = Locale(identifier: "en_US_POSIX")
        inFmt.dateFormat = "yyyy-MM-dd"
        guard let d = inFmt.date(from: isoDate) else { return isoDate }
        let outFmt = DateFormatter()
        outFmt.locale = Locale(identifier: "en_US_POSIX")
        outFmt.dateFormat = "d MMM"
        return outFmt.string(from: d)
    }

    private static func formatTimeSpan(arr: String?, dep: String?) -> String {
        let a = arr ?? ""
        let d = dep ?? ""
        if !a.isEmpty && !d.isEmpty { return "\(a)–\(d)" }
        if !a.isEmpty { return "Arr \(a)" }
        if !d.isEmpty { return "Dep \(d)" }
        return ""
    }

    static func formatUpdatedTimestamp(_ isoString: String) -> String {
        guard !isoString.isEmpty else { return "" }
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let parsed = iso.date(from: isoString) ?? ISO8601DateFormatter().date(from: isoString)
        guard let date = parsed else { return isoString }
        let out = DateFormatter()
        out.dateFormat = "d MMM, HH:mm"
        return out.string(from: date)
    }
}
