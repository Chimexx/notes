import SwiftUI

// The Reminders section: Upcoming (pinned first, then by day) and Completed, filtered by category,
// with an editor that suggests times from what you type.

struct RemindersView: View {
    @ObservedObject private var store = ReminderStore.shared
    @Local private var tab = 0
    @Local private var category: RCategory? = nil
    @Local private var editing: Reminder? = nil
    @Local private var isNew = false
    @Local private var confirmClear = false
    @Local private var now = nowMs()
    private let tick = Timer.publish(every: 30, on: .main, in: .common).autoconnect()

    var body: some View {
        let upcoming = store.live.filter { !$0.completed(now) }
        let done = store.live.filter { $0.completed(now) }
        let shown = (tab == 0 ? upcoming : done).filter { category == nil || $0.category == category }
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Text("Reminders").font(.system(size: 30, weight: .bold)).foregroundStyle(Palette.ink)
                Text("\(upcoming.count) upcoming · \(done.count) completed").font(.system(size: 13)).foregroundStyle(Mac.muted)
            }
            .padding(.top, 34)

            HStack(spacing: 12) {
                Segmented(tab: $tab)
                Spacer()
                Button(action: { isNew = true; editing = Reminder() }) {
                    HStack(spacing: 6) {
                        Glyph(g: .plus, size: 16, color: .white)
                        Text("New reminder").font(.system(size: 13, weight: .semibold)).foregroundStyle(.white)
                    }
                    .padding(.horizontal, 14).frame(height: 36)
                    .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.blue))
                    .contentShape(Rectangle())
                }
                .buttonStyle(PressStyle())
                .keyboardShortcut("r", modifiers: [.command, .shift])
                .help("New reminder (⇧⌘R)")
            }
            .padding(.top, 18).padding(.trailing, 30)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    CatChip(text: "All", on: category == nil, dot: nil) { category = nil }
                    ForEach(RCategory.allCases) { c in CatChip(text: c.label, on: category == c, dot: c.color) { category = category == c ? nil : c } }
                }
                .padding(.vertical, 2).padding(.trailing, 30)
            }
            .padding(.top, 12).padding(.bottom, 8)

            ScrollView {
                LazyVStack(alignment: .leading, spacing: 8) {
                    if shown.isEmpty {
                        VStack(spacing: 8) {
                            Glyph(g: tab == 0 ? .bell : .tick, size: 36, color: Mac.muted)
                            Text(tab == 0 ? "Nothing coming up" : "No completed reminders").font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.ink)
                            Text(tab == 0 ? "Click New reminder and type something like “Call mum tomorrow at 5pm” or “Ada’s birthday 12 March”."
                                          : "Reminders whose time has passed, or that you tick off, show here.")
                                .font(.system(size: 13)).foregroundStyle(Mac.muted).multilineTextAlignment(.center).frame(maxWidth: 360)
                        }
                        .frame(maxWidth: .infinity).padding(.top, 70)
                    }
                    if tab == 0 {
                        let pinned = shown.filter { $0.pinned }.sorted { ($0.next(after: now) ?? .max) < ($1.next(after: now) ?? .max) }
                        let rest = shown.filter { !$0.pinned }.sorted { ($0.next(after: now) ?? .max) < ($1.next(after: now) ?? .max) }
                        if !pinned.isEmpty {
                            GroupHead(text: "Pinned")
                            ForEach(pinned) { r in row(r) }
                        }
                        ForEach(groups(rest), id: \.0) { g in
                            GroupHead(text: g.0)
                            ForEach(g.1) { r in row(r) }
                        }
                    } else {
                        ForEach(shown.sorted { max($0.anchor, $0.doneThrough) > max($1.anchor, $1.doneThrough) }) { r in row(r) }
                        if !shown.isEmpty {
                            Button(action: { confirmClear = true }) {
                                HStack(spacing: 6) {
                                    Glyph(g: .trash, size: 15, color: Color(hex: 0xE5534B))
                                    Text("Clear completed").font(.system(size: 13, weight: .medium)).foregroundStyle(Color(hex: 0xE5534B))
                                }
                                .padding(.horizontal, 12).frame(height: 30).contentShape(Rectangle())
                            }
                            .buttonStyle(PressStyle())
                            .frame(maxWidth: .infinity).padding(.top, 8)
                        }
                    }
                }
                .padding(.bottom, 30).padding(.trailing, 30)
            }
        }
        .padding(.leading, 30)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .onReceive(tick) { _ in now = nowMs() }
        .sheet(item: Binding(get: { editing }, set: { editing = $0 })) { r in
            ReminderEditorSheet(initial: r, isNew: isNew) { editing = nil }
        }
        .alert("Clear completed reminders?", isPresented: $confirmClear) {
            Button("Clear", role: .destructive) { for r in done { store.delete(r.id) } }
            Button("Cancel", role: .cancel) {}
        } message: { Text("They are removed from all your devices.") }
    }

    private func row(_ r: Reminder) -> some View {
        ReminderRowView(r: r, now: now) { isNew = false; editing = r }
    }

    private func groups(_ list: [Reminder]) -> [(String, [Reminder])] {
        let cal = Calendar.current
        var order: [String] = []
        var map: [String: [Reminder]] = [:]
        for r in list {
            let t = Date(timeIntervalSince1970: Double(r.next(after: now) ?? 0) / 1000)
            let diff = cal.dateComponents([.day], from: cal.startOfDay(for: Date()), to: cal.startOfDay(for: t)).day ?? 0
            let name = diff <= 0 ? "Today" : diff == 1 ? "Tomorrow" : diff < 7 ? "This week" : diff < 31 ? "This month" : "Later"
            if map[name] == nil { order.append(name) }
            map[name, default: []].append(r)
        }
        return order.map { ($0, map[$0]!) }
    }
}

private struct GroupHead: View {
    let text: String
    var body: some View {
        Text(text).font(.system(size: 15, weight: .semibold)).foregroundStyle(Palette.ink).padding(.top, 14).padding(.bottom, 2).padding(.leading, 4)
    }
}

private struct Segmented: View {
    @Binding var tab: Int
    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(["Upcoming", "Completed"].enumerated()), id: \.offset) { i, t in
                Button(action: { withAnimation(.easeOut(duration: 0.18)) { tab = i } }) {
                    Text(t).font(.system(size: 13, weight: .semibold)).foregroundStyle(tab == i ? Color.white : Palette.ink)
                        .frame(width: 104, height: 30)
                        .background(RoundedRectangle(cornerRadius: 9, style: .continuous).fill(tab == i ? Palette.blue : Color.clear))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(3)
        .glass(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

struct CatChip: View {
    let text: String
    let on: Bool
    let dot: Color?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let dot { Circle().fill(dot).frame(width: 8, height: 8) }
                Text(text).font(.system(size: 12.5, weight: .medium)).foregroundStyle(on ? Palette.blue : Palette.ink)
            }
            .padding(.horizontal, 12).frame(height: 30)
            .background(Capsule().fill(on ? Palette.blue.opacity(0.14) : Mac.hover))
            .overlay(Capsule().stroke(on ? Palette.blue : Color.clear, lineWidth: 1))
            .contentShape(Capsule())
        }
        .buttonStyle(PressStyle())
    }
}

private struct ReminderRowView: View {
    let r: Reminder
    let now: Int64
    let open: () -> Void
    @Local private var hover = false

    var body: some View {
        let completed = r.completed(now)
        let next = r.next(after: now)
        HStack(spacing: 12) {
            Button(action: { if completed { ReminderStore.shared.restore(r.id) } else { withAnimation { ReminderStore.shared.complete(r.id) } } }) {
                ZStack {
                    Circle().stroke(r.category.color, lineWidth: 2).frame(width: 20, height: 20)
                    if completed { Circle().fill(r.category.color).frame(width: 20, height: 20); Glyph(g: .tick, size: 13, color: .white) }
                }
                .frame(width: 30, height: 30).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help(completed ? "Move back to Upcoming" : (r.repeatRule == .none ? "Mark as done" : "Done for this time"))
            VStack(alignment: .leading, spacing: 4) {
                Text(r.title.isEmpty ? "Untitled" : r.title).font(.system(size: 14.5, weight: .semibold)).strikethrough(completed)
                    .foregroundStyle(completed ? Mac.muted : Palette.ink).lineLimit(2)
                HStack(spacing: 8) {
                    Text(whenText(next ?? r.anchor, allDay: r.allDay, now: now)).font(.system(size: 12.5))
                        .foregroundStyle(!completed && (next ?? .max) - now < 3_600_000 ? Palette.blue : Mac.muted)
                    HStack(spacing: 5) {
                        Circle().fill(r.category.color).frame(width: 7, height: 7)
                        Text(r.category.label).font(.system(size: 11.5, weight: .medium)).foregroundStyle(Palette.ink)
                    }
                    .padding(.horizontal, 8).frame(height: 20).background(Capsule().fill(r.category.color.opacity(0.15)))
                    if r.repeatRule != .none {
                        HStack(spacing: 4) {
                            Glyph(g: .cycle, size: 11, color: Mac.muted)
                            Text(Recur.describe(r)).font(.system(size: 11.5)).foregroundStyle(Palette.ink).lineLimit(1)
                        }
                        .padding(.horizontal, 8).frame(height: 20).background(Capsule().fill(Mac.hover))
                    }
                }
            }
            Spacer(minLength: 0)
            if !completed {
                Button(action: { ReminderStore.shared.togglePin(r.id) }) {
                    Glyph(g: .pin, size: 17, color: r.pinned ? Palette.blue : Mac.muted, fill: r.pinned)
                        .frame(width: 30, height: 30).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .opacity(r.pinned || hover ? 1 : 0.5)
                .help(r.pinned ? "Unpin" : "Pin to top")
            }
        }
        .padding(.horizontal, 10).padding(.vertical, 10)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(hover ? Mac.hover.opacity(1.6) : Mac.hover))
        .contentShape(Rectangle())
        .onTapGesture(perform: open)
        .onHover { hover = $0 }
    }
}

// MARK: - Editor

struct ReminderEditorSheet: View {
    let initial: Reminder
    let isNew: Bool
    let close: () -> Void
    @Local private var title = ""
    @Local private var details = ""
    @Local private var at = Date()
    @Local private var allDay = false
    @Local private var rule: RepeatRule = .none
    @Local private var weekdays = 0
    @Local private var category: RCategory = .personal
    @Local private var pinned = false
    @Local private var chosen: String? = nil
    @Local private var loaded = false
    @Local private var confirmDelete = false

    private var draft: Reminder {
        var r = initial
        r.title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        r.details = details.trimmingCharacters(in: .whitespacesAndNewlines)
        r.anchor = Int64(at.timeIntervalSince1970 * 1000)
        r.allDay = allDay; r.repeatRule = rule; r.weekdays = rule == .weekly ? weekdays : 0
        r.category = category; r.pinned = pinned
        if r.anchor != initial.anchor || rule != initial.repeatRule { r.doneThrough = 0 }
        return r
    }

    var body: some View {
        let d = draft
        let next = d.next()
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text(isNew ? "New reminder" : "Edit reminder").font(.system(size: 18, weight: .semibold)).foregroundStyle(Palette.ink)
                Spacer()
                Button(action: { pinned.toggle() }) { Glyph(g: .pin, size: 18, color: pinned ? Palette.blue : Mac.muted, fill: pinned) }
                    .buttonStyle(.plain).help(pinned ? "Unpin" : "Pin to top")
            }
            TextField("What should I remind you about?", text: $title)
                .textFieldStyle(.plain).font(.system(size: 17, weight: .medium))
                .padding(.horizontal, 12).frame(height: 40)
                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Mac.hover))
                .onChange(of: title) { _ in chosen = nil }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(Suggest.choices(title)) { s in
                        Button(action: { apply(s) }) {
                            HStack(spacing: 5) {
                                if s.detected { Glyph(g: .sparkle, size: 12, color: Palette.blue) }
                                Text(s.label).font(.system(size: 12.5, weight: .medium)).foregroundStyle(Palette.ink)
                            }
                            .padding(.horizontal, 11).frame(height: 28)
                            .background(Capsule().fill(s.detected ? Palette.blue.opacity(0.14) : Mac.hover))
                            .overlay(Capsule().stroke(chosen == s.label || s.detected ? Palette.blue : Color.clear, lineWidth: 1))
                            .contentShape(Capsule())
                        }
                        .buttonStyle(PressStyle())
                    }
                }
            }

            VStack(alignment: .leading, spacing: 10) {
                Text(whenText(next ?? d.anchor, allDay: allDay)).font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(next == nil ? Color(hex: 0xE5534B) : Palette.ink)
                Text(next == nil ? "This time has passed. Pick a later time or make it repeat." : (rule == .none ? "Does not repeat" : Recur.describe(d)))
                    .font(.system(size: 12)).foregroundStyle(next == nil ? Color(hex: 0xE5534B) : Mac.muted)
                HStack(alignment: .top, spacing: 18) {
                    DatePicker("", selection: $at, displayedComponents: .date)
                        .datePickerStyle(.graphical).labelsHidden().frame(width: 230)
                    VStack(alignment: .leading, spacing: 10) {
                        Toggle("All day", isOn: $allDay).toggleStyle(.switch)
                        if !allDay {
                            DatePicker("Time", selection: $at, displayedComponents: .hourAndMinute)
                                .datePickerStyle(.stepperField)
                            HStack(spacing: 6) {
                                ForEach([9, 12, 15, 18, 21], id: \.self) { h in
                                    let on = Calendar.current.component(.hour, from: at) == h && Calendar.current.component(.minute, from: at) == 0
                                    Button(action: { at = Calendar.current.date(bySettingHour: h, minute: 0, second: 0, of: at) ?? at; chosen = nil }) {
                                        Text(h == 12 ? "12 PM" : h < 12 ? "\(h) AM" : "\(h - 12) PM").font(.system(size: 11.5, weight: .medium))
                                            .foregroundStyle(on ? Color.white : Palette.ink)
                                            .padding(.horizontal, 8).frame(height: 24)
                                            .background(Capsule().fill(on ? Palette.blue : Mac.hover))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        Text("Repeat").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted).padding(.top, 4)
                        HStack(spacing: 6) {
                            ForEach(RepeatRule.allCases) { r in CatChip(text: r.short, on: rule == r, dot: nil) { rule = r; chosen = nil } }
                        }
                        if rule == .weekly {
                            let own = Recur.bit(Calendar.current.component(.weekday, from: at))
                            let mask = weekdays == 0 ? own : weekdays
                            HStack(spacing: 5) {
                                ForEach(0..<7, id: \.self) { i in
                                    let on = mask & (1 << i) != 0
                                    Button(action: { let m = mask ^ (1 << i); weekdays = m == 0 ? own : m }) {
                                        Text(String(weekdayShort[i].prefix(1))).font(.system(size: 12, weight: .semibold))
                                            .foregroundStyle(on ? Color.white : Palette.ink)
                                            .frame(width: 28, height: 28).background(Circle().fill(on ? Palette.blue : Mac.hover))
                                    }
                                    .buttonStyle(.plain).help(weekdayShort[i])
                                }
                            }
                        }
                    }
                }
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Mac.hover))

            Text("Category").font(.system(size: 12, weight: .semibold)).foregroundStyle(Mac.muted)
            HStack(spacing: 6) {
                ForEach(RCategory.allCases) { c in CatChip(text: c.label, on: category == c, dot: c.color) { category = c } }
            }
            TextField("Add details", text: $details, axis: .vertical)
                .textFieldStyle(.plain).font(.system(size: 13.5)).lineLimit(2...5)
                .padding(10).background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Mac.hover))

            HStack {
                if !isNew {
                    Button("Delete", role: .destructive) { confirmDelete = true }.foregroundStyle(Color(hex: 0xE5534B))
                }
                Spacer()
                Button("Cancel", action: close).keyboardShortcut(.cancelAction)
                Button(isNew ? "Set reminder" : "Save") { ReminderStore.shared.save(draft); close() }
                    .keyboardShortcut(.defaultAction)
                    .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty || next == nil)
            }
        }
        .padding(22)
        .frame(width: 600)
        .onAppear {
            guard !loaded else { return }
            loaded = true
            title = initial.title; details = initial.details
            at = initial.anchor > 0 ? Date(timeIntervalSince1970: Double(initial.anchor) / 1000)
                : Calendar.current.date(bySettingHour: Calendar.current.component(.hour, from: Date()) + 1, minute: 0, second: 0, of: Date()) ?? Date().addingTimeInterval(3600)
            allDay = initial.allDay; rule = initial.repeatRule; weekdays = initial.weekdays
            category = initial.category; pinned = initial.pinned
        }
        .alert("Delete this reminder?", isPresented: $confirmDelete) {
            Button("Delete", role: .destructive) { ReminderStore.shared.delete(initial.id); close() }
            Button("Cancel", role: .cancel) {}
        } message: { Text("It is removed from all your devices.") }
    }

    private func apply(_ s: WhenChoice) {
        at = Date(timeIntervalSince1970: Double(s.at) / 1000)
        allDay = s.allDay; rule = s.repeatRule; weekdays = s.weekdays
        if let c = s.category { category = c }
        chosen = s.label
    }
}
