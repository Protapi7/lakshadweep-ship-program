import SwiftUI

struct ProgramEditorSheet: View {
    @Environment(\.dismiss) private var dismiss

    let isNew: Bool
    let existingId: UUID
    let sourcePdfName: String
    let onSave: (ShipProgram) -> Void

    @State private var shipName: String
    @State private var voyageNumber: String
    @State private var originPort: String
    @State private var route: String
    @State private var departureDate: String
    @State private var arrivalDate: String
    @State private var releaseDate: String
    @State private var status: String
    @State private var classes: String
    @State private var notes: String

    @State private var showDeparturePicker = false
    @State private var showArrivalPicker = false
    @State private var showReleasePicker = false
    @State private var pickerDate = Date()

    init(program: ShipProgram?, onSave: @escaping (ShipProgram) -> Void) {
        self.isNew = (program == nil)
        self.existingId = program?.id ?? UUID()
        self.sourcePdfName = program?.sourcePdfName ?? "Manual"
        self.onSave = onSave

        _shipName = State(initialValue: program?.shipName ?? "")
        _voyageNumber = State(initialValue: program?.voyageNumber ?? "")
        _originPort = State(initialValue: program?.originPort ?? "Kochi")
        _route = State(initialValue: program?.route ?? "")
        _departureDate = State(initialValue: program?.departureDate ?? "")
        _arrivalDate = State(initialValue: program?.arrivalDate ?? "")
        _releaseDate = State(initialValue: program?.releaseDate ?? "")
        _status = State(initialValue: program?.status ?? ProgramStatus.scheduled.rawValue)
        _classes = State(initialValue: program?.classes ?? "1st Class, 2nd Class, Bunk")
        _notes = State(initialValue: program?.notes ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Ship / Vessel") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(LakshadweepConstants.ships, id: \.self) { ship in
                                Button(ship) {
                                    shipName = ship
                                }
                                .buttonStyle(.bordered)
                                .tint(shipName == ship ? .teal : .secondary)
                                .font(.caption)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                    TextField("Ship Name *", text: $shipName)
                    TextField("Voyage No. (e.g. VOY-114)", text: $voyageNumber)
                    TextField("Origin Port", text: $originPort)
                }

                Section("Route & Islands") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(LakshadweepConstants.islandsAndPorts, id: \.self) { island in
                                Button("+ \(island)") {
                                    let trimmed = route.trimmingCharacters(in: .whitespacesAndNewlines)
                                    route = trimmed.isEmpty ? island : "\(trimmed) → \(island)"
                                }
                                .buttonStyle(.bordered)
                                .font(.caption)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                    TextField("Route (e.g. Kochi → Kavaratti → Kochi)", text: $route)
                }

                Section("Sailing Dates") {
                    HStack {
                        TextField("Departure (YYYY-MM-DD HH:MM)", text: $departureDate)
                        Button("Pick") {
                            pickerDate = DateHelper.parseDateTime(departureDate) ?? Date()
                            showDeparturePicker.toggle()
                        }
                        .buttonStyle(.bordered)
                    }
                    if showDeparturePicker {
                        DatePicker("Departure", selection: $pickerDate, displayedComponents: [.date, .hourAndMinute])
                            .datePickerStyle(.graphical)
                            .onChange(of: pickerDate) { newValue in
                                departureDate = DateHelper.formatStandard(newValue)
                            }
                    }

                    HStack {
                        TextField("Arrival / Return (YYYY-MM-DD HH:MM)", text: $arrivalDate)
                        Button("Pick") {
                            pickerDate = DateHelper.parseDateTime(arrivalDate) ?? Date()
                            showArrivalPicker.toggle()
                        }
                        .buttonStyle(.bordered)
                    }
                    if showArrivalPicker {
                        DatePicker("Arrival", selection: $pickerDate, displayedComponents: [.date, .hourAndMinute])
                            .datePickerStyle(.graphical)
                            .onChange(of: pickerDate) { newValue in
                                arrivalDate = DateHelper.formatStandard(newValue)
                            }
                    }
                }

                Section("Ticket Release Date") {
                    HStack {
                        TextField("Release Date (YYYY-MM-DD HH:MM)", text: $releaseDate)
                        Button("Pick") {
                            pickerDate = DateHelper.parseDateTime(releaseDate) ?? Date()
                            showReleasePicker.toggle()
                        }
                        .buttonStyle(.bordered)
                        .tint(.orange)
                    }
                    if showReleasePicker {
                        DatePicker("Release Date", selection: $pickerDate, displayedComponents: [.date, .hourAndMinute])
                            .datePickerStyle(.graphical)
                            .onChange(of: pickerDate) { newValue in
                                releaseDate = DateHelper.formatStandard(newValue)
                            }
                    }
                }

                Section("Status & Details") {
                    Picker("Status", selection: $status) {
                        ForEach(ProgramStatus.allCases) { st in
                            Text(st.rawValue).tag(st.rawValue)
                        }
                    }
                    TextField("Classes / Capacity", text: $classes)
                    TextField("Notes / Remarks", text: $notes, axis: .vertical)
                        .lineLimit(2...5)
                }
            }
            .navigationTitle(isNew ? "Add Ship Program" : "Edit Ship Program")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        let cleanShip = shipName.trimmingCharacters(in: .whitespacesAndNewlines)
                        let cleanOrigin = originPort.trimmingCharacters(in: .whitespacesAndNewlines)
                        let cleanRoute = route.trimmingCharacters(in: .whitespacesAndNewlines)
                        let finalProgram = ShipProgram(
                            id: existingId,
                            shipName: cleanShip.isEmpty ? "Lakshadweep Vessel" : cleanShip,
                            voyageNumber: voyageNumber.trimmingCharacters(in: .whitespacesAndNewlines),
                            originPort: cleanOrigin.isEmpty ? "Kochi" : cleanOrigin,
                            route: cleanRoute.isEmpty ? "\(cleanOrigin.isEmpty ? "Kochi" : cleanOrigin) → Lakshadweep" : cleanRoute,
                            departureDate: departureDate.trimmingCharacters(in: .whitespacesAndNewlines),
                            arrivalDate: arrivalDate.trimmingCharacters(in: .whitespacesAndNewlines),
                            releaseDate: releaseDate.trimmingCharacters(in: .whitespacesAndNewlines),
                            status: status,
                            classes: classes.trimmingCharacters(in: .whitespacesAndNewlines),
                            notes: notes.trimmingCharacters(in: .whitespacesAndNewlines),
                            sourcePdfName: sourcePdfName,
                            updatedAt: Date()
                        )
                        onSave(finalProgram)
                        dismiss()
                    }
                    .fontWeight(.bold)
                }
            }
        }
    }
}

struct QuickReleaseDateSheet: View {
    @Environment(\.dismiss) private var dismiss

    let program: ShipProgram
    let onSave: (String) -> Void

    @State private var releaseText: String
    @State private var selectedDate: Date

    init(program: ShipProgram, onSave: @escaping (String) -> Void) {
        self.program = program
        self.onSave = onSave
        _releaseText = State(initialValue: program.releaseDate)
        _selectedDate = State(initialValue: DateHelper.parseDateTime(program.releaseDate) ?? Date())
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(program.shipName)
                        .font(.headline)
                    Text(program.route)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }

                Section("Release Date & Time") {
                    TextField("YYYY-MM-DD HH:MM", text: $releaseText)
                    DatePicker("Pick Date & Time", selection: $selectedDate, displayedComponents: [.date, .hourAndMinute])
                        .datePickerStyle(.graphical)
                        .onChange(of: selectedDate) { newDate in
                            releaseText = DateHelper.formatStandard(newDate)
                        }
                }

                Section {
                    Button("Set Today 10:00 AM") {
                        let d = "\(DateHelper.formatDateOnly(Date())) 10:00"
                        releaseText = d
                        if let parsed = DateHelper.parseDateTime(d) { selectedDate = parsed }
                    }
                    Button("Set Tomorrow 10:00 AM") {
                        let tomorrow = Calendar.current.date(byAdding: .day, value: 1, to: Date()) ?? Date()
                        let d = "\(DateHelper.formatDateOnly(tomorrow)) 10:00"
                        releaseText = d
                        if let parsed = DateHelper.parseDateTime(d) { selectedDate = parsed }
                    }
                    Button("Clear Release Date", role: .destructive) {
                        onSave("")
                        dismiss()
                    }
                }
            }
            .navigationTitle("Edit Release Date")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Update") {
                        onSave(releaseText.trimmingCharacters(in: .whitespacesAndNewlines))
                        dismiss()
                    }
                    .fontWeight(.bold)
                }
            }
        }
    }
}
