import SwiftUI

/// Notification options: new alerts, booking-opening reminders, and which vessels to watch.
struct NotificationSettingsView: View {
    @ObservedObject private var manager = NotificationManager.shared
    @Environment(\.dismiss) private var dismiss

    private let leadOptions = [0, 5, 10, 15, 30, 60]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Toggle("Notifications", isOn: $manager.enabled)
                }

                Section(header: Text("What to notify me about")) {
                    Toggle("All new alerts (cancellations, weather warnings, changes)", isOn: $manager.newAlerts)
                    Toggle("Ticket booking opening time", isOn: $manager.bookingOpens)
                    if manager.bookingOpens {
                        Picker("Remind me", selection: $manager.leadMinutes) {
                            ForEach(leadOptions, id: \.self) { minutes in
                                Text(minutes == 0 ? "At opening time" : "\(minutes) minutes before").tag(minutes)
                            }
                        }
                        NavigationLink {
                            VesselPickerView()
                        } label: {
                            HStack {
                                Text("Vessels")
                                Spacer()
                                Text(manager.vessels.isEmpty ? "All" : "\(manager.vessels.count) selected")
                                    .foregroundColor(.secondary)
                            }
                        }
                    }
                }
                .disabled(!manager.enabled)

                Section(footer: Text("Booking-time reminders are scheduled on your phone and arrive at the right time. New alerts are checked in the background; iPhone decides how often, so they can be delayed. Opening the app always checks right away.")) {
                    Button("Send test notification") {
                        Task { await manager.sendTest() }
                    }
                }
            }
            .navigationTitle("Notifications")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .onDisappear {
            Task { await manager.applyChanges() }
        }
    }
}

private struct VesselPickerView: View {
    @ObservedObject private var manager = NotificationManager.shared

    var body: some View {
        List {
            Section(footer: Text("Choose the vessels you want booking-time notifications for. None selected means all vessels.")) {
                ForEach(manager.knownVessels, id: \.self) { name in
                    Button {
                        if manager.vessels.contains(name) {
                            manager.vessels.remove(name)
                        } else {
                            manager.vessels.insert(name)
                        }
                    } label: {
                        HStack {
                            Text(name).foregroundColor(.primary)
                            Spacer()
                            if manager.vessels.contains(name) {
                                Image(systemName: "checkmark").foregroundColor(.accentColor)
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("Vessels")
        .navigationBarTitleDisplayMode(.inline)
    }
}
