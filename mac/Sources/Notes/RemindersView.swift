import Combine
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
            .padding(.top, 14)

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
                                          : "Reminders you tick off show here.")
                                .font(.system(size: 13)).foregroundStyle(Mac.muted).multilineTextAlignment(.center).frame(maxWidth: 360)
                        }
                        .frame(maxWidth: .infinity).padding(.top, 70)
                    }
                    if tab == 0 {
                        // Missed one-offs stay at the top until they are ticked off.
                        let late = shown.filter { $0.overdue(now) }.sorted { $0.anchor > $1.anchor }
                        if !late.isEmpty {
                            GroupHead(text: "Overdue", color: Color(hex: 0xE5534B))
                            ForEach(late) { r in row(r) }
                        }
                        let pinned = shown.filter { $0.pinned && !$0.overdue(now) }.sorted { ($0.next(after: now) ?? .max) < ($1.next(after: now) ?? .max) }
                        let rest = shown.filter { !$0.pinned && !$0.overdue(now) }.sorted { ($0.next(after: now) ?? .max) < ($1.next(after: now) ?? .max) }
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
    var color: Color = Palette.ink
    var body: some View {
        Text(text).font(.system(size: 15, weight: .semibold)).foregroundStyle(color).padding(.top, 14).padding(.bottom, 2).padding(.leading, 4)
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
        let late = r.overdue(now)
        let next = r.next(after: now)
        let note = r.noteId.isEmpty ? nil : Store.shared.note(r.noteId).flatMap { $0.trashedAt == nil ? $0 : nil }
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
                    Text((late ? "Overdue · " : "") + whenText(next ?? r.anchor, allDay: r.allDay, now: now)).font(.system(size: 12.5))
                        .foregroundStyle(late ? Color(hex: 0xE5534B) : (!completed && (next ?? .max) - now < 3_600_000 ? Palette.blue : Mac.muted))
                    if let note = note {
                        Button(action: { RemindersNav.shared.note = note.id }) {
                            HStack(spacing: 4) {
                                Glyph(g: .note, size: 11, color: Palette.blue)
                                Text(note.title.isEmpty ? "Note" : note.title).font(.system(size: 11.5, weight: .medium)).foregroundStyle(Palette.blue).lineLimit(1)
                            }
                            .padding(.horizontal, 8).frame(height: 20).frame(maxWidth: 160).background(Capsule().fill(Palette.blue.opacity(0.14)))
                        }
                        .buttonStyle(.plain).help("Open the note")
                    }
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
    @Local private var early = -1
    @Local private var nag = 0
    @Local private var chosen: String? = nil
    @Local private var loaded = false
    @Local private var confirmDelete = false

    private var draft: Reminder {
        var r = initial
        r.title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        r.details = details.trimmingCharacters(in: .whitespacesAndNewlines)
        r.anchor = Int64(at.timeIntervalSince1970 * 1000)
        r.allDay = allDay; r.repeatRule = rule; r.weekdays = rule == .weekly ? weekdays : 0
        r.category = category; r.pinned = pinned; r.early = early; r.nag = nag
        if r.anchor != initial.anchor || rule != initial.repeatRule { r.doneThrough = 0 }
        return r
    }

    var body: some View {
        let d = draft
        let next = d.next()
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                TextField("", text: $title, axis: .vertical)
                    .textFieldStyle(.plain).lineLimit(1...3)
                    .hint("What should I remind you about?", when: title.isEmpty)
                    .font(.system(size: 21, weight: .semibold))
                    .onChange(of: title) { _ in chosen = nil }
                Button(action: { pinned.toggle() }) {
                    Glyph(g: .pin, size: 18, color: pinned ? Palette.blue : Mac.muted, fill: pinned)
                        .frame(width: 32, height: 32).background(Circle().fill(pinned ? Palette.blue.opacity(0.14) : Mac.hover)).contentShape(Circle())
                }
                .buttonStyle(PressStyle()).help(pinned ? "Unpin" : "Pin to top")
            }
            TextField("", text: $details, axis: .vertical)
                .textFieldStyle(.plain).foregroundStyle(Palette.ink.opacity(0.8)).lineLimit(1...4)
                .hint("Add notes", when: details.isEmpty)
                .font(.system(size: 13.5)).padding(.top, 4)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(Suggest.choices(title)) { s in SuggestChip(s: s, on: chosen == s.label) { apply(s) } }
                }
                .padding(.vertical, 2)
            }
            .padding(.top, 14)

            HStack(alignment: .top, spacing: 16) {
                MonthPicker(day: $at) { chosen = nil }
                    .padding(14).frame(width: 286)
                    .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.primary.opacity(0.045)))
                options
            }
            .padding(.top, 14)

            HStack(spacing: 10) {
                Glyph(g: .bell, size: 16, color: next == nil ? Color(hex: 0xE5534B) : Palette.blue)
                Text(next == nil ? "This time has passed. Pick a later one or make it repeat."
                     : whenText(next!, allDay: allDay) + (rule == .none ? "" : " · " + Recur.describe(d)))
                    .font(.system(size: 12.5, weight: .medium)).foregroundStyle(next == nil ? Color(hex: 0xE5534B) : Palette.ink).lineLimit(2)
                Spacer(minLength: 10)
                if !isNew {
                    Button(role: .destructive, action: { confirmDelete = true }) { Text("Delete") }.controlSize(.large)
                }
                Button("Cancel", action: close).keyboardShortcut(.cancelAction).controlSize(.large)
                Button(isNew ? "Add Reminder" : "Save") { ReminderStore.shared.save(draft); close() }
                    .keyboardShortcut(.defaultAction)
                    .buttonStyle(.borderedProminent).controlSize(.large)
                    .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty || next == nil)
            }
            .padding(.top, 18)
        }
        .foregroundStyle(Palette.ink)
        .padding(22)
        .frame(width: 660)
        .fixedSize(horizontal: false, vertical: true)
        .navigationTitle(isNew ? "New Reminder" : "Edit Reminder")
        .onAppear {
            guard !loaded else { return }
            loaded = true
            title = initial.title; details = initial.details
            // The next full hour, which late in the evening is tomorrow.
            at = initial.anchor > 0 ? Dates.date(initial.anchor)
                : Calendar.current.nextDate(after: Date(), matching: DateComponents(minute: 0, second: 0), matchingPolicy: .nextTime) ?? Date().addingTimeInterval(3600)
            allDay = initial.allDay; rule = initial.repeatRule; weekdays = initial.weekdays; early = initial.early; nag = initial.nag
            category = initial.category; pinned = initial.pinned
        }
        .alert("Delete this reminder?", isPresented: $confirmDelete) {
            Button("Delete", role: .destructive) { ReminderStore.shared.delete(initial.id); close() }
            Button("Cancel", role: .cancel) {}
        } message: { Text("It is removed from all your devices.") }
    }

    private var options: some View {
        VStack(spacing: 0) {
            OptionRow(g: .cal, label: "Date") {
                DatePicker("", selection: $at, displayedComponents: .date).labelsHidden().datePickerStyle(.field)
            }
            OptionRow(g: .clock, label: "All day") { Toggle("", isOn: $allDay).labelsHidden().toggleStyle(.switch).controlSize(.small) }
            if !allDay {
                OptionRow(g: nil, label: "Time") {
                    HStack(spacing: 6) {
                        DatePicker("", selection: $at, displayedComponents: .hourAndMinute).labelsHidden().datePickerStyle(.field)
                        Menu {
                            ForEach(0..<48, id: \.self) { i in Button(Dates.time(hour: i / 2, minute: i % 2 * 30)) { set(hour: i / 2, minute: i % 2 * 30) } }
                        } label: { Image(systemName: "chevron.up.chevron.down") }
                        .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize().help("Common times")
                    }
                }
            }
            OptionRow(g: .cycle, label: "Repeat") {
                Picker("", selection: $rule) {
                    Text("Never").tag(RepeatRule.none)
                    Divider()
                    Text("Every day").tag(RepeatRule.daily)
                    Text("Every week").tag(RepeatRule.weekly)
                    Text("Every month").tag(RepeatRule.monthly)
                    Text("Every year").tag(RepeatRule.yearly)
                }
                .labelsHidden().fixedSize()
                .onChange(of: rule) { _ in chosen = nil }
            }
            if rule == .weekly {
                let own = Recur.bit(Calendar.current.component(.weekday, from: at))
                let mask = weekdays == 0 ? own : weekdays
                HStack(spacing: 5) {
                    ForEach(0..<7, id: \.self) { i in
                        let on = mask & (1 << i) != 0
                        Button(action: { let m = mask ^ (1 << i); weekdays = m == 0 ? own : m }) {
                            Text(String(weekdayShort[i].prefix(1))).font(.system(size: 12, weight: .semibold)).foregroundStyle(on ? Color.white : Palette.ink)
                                .frame(width: 28, height: 28).background(Circle().fill(on ? Palette.blue : Color.primary.opacity(0.07))).contentShape(Circle())
                        }
                        .buttonStyle(.plain).help(weekdayShort[i])
                    }
                }
                .frame(maxWidth: .infinity, alignment: .trailing).padding(.top, 8).padding(.bottom, 10)
            }
            OptionRow(g: .bell, label: "Early alert") {
                Picker("", selection: Binding(get: { Reminder.earlyFor(early, allDay: allDay, category: category) }, set: { early = $0 })) {
                    ForEach(Reminder.earlyChoices.filter { !(allDay && $0.0 > 0 && $0.0 < 1440) }, id: \.0) { c in Text(c.1).tag(c.0) }
                }
                .labelsHidden().fixedSize()
            }
            OptionRow(g: .sync, label: "Until done") {
                Picker("", selection: $nag) {
                    Text("Remind once").tag(0)
                    Text("Every 15 minutes").tag(15)
                    Text("Every 30 minutes").tag(30)
                    Text("Every hour").tag(60)
                }
                .labelsHidden().fixedSize().help("Keep reminding until it is marked done")
            }
            OptionRow(g: .tag, label: "Category", last: true) {
                HStack(spacing: 7) {
                    Circle().fill(category.color).frame(width: 9, height: 9)
                    Picker("", selection: $category) { ForEach(RCategory.allCases) { c in Text(c.label).tag(c) } }.labelsHidden().fixedSize()
                }
            }
        }
        .padding(.horizontal, 14)
        .frame(maxWidth: .infinity)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.primary.opacity(0.045)))
    }

    private func set(hour: Int, minute: Int) {
        at = Calendar.current.date(bySettingHour: hour, minute: minute, second: 0, of: at) ?? at
        chosen = nil
    }

    private func apply(_ s: WhenChoice) {
        at = Date(timeIntervalSince1970: Double(s.at) / 1000)
        allDay = s.allDay; rule = s.repeatRule; weekdays = s.weekdays
        if let c = s.category { category = c }
        chosen = s.label
    }
}

/// One setting: an icon, its name, and the control on the right.
private struct OptionRow<Control: View>: View {
    let g: G?
    let label: String
    var last = false
    @ViewBuilder let control: () -> Control
    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                if let g { Glyph(g: g, size: 16, color: Mac.muted) } else { Color.clear.frame(width: 16, height: 16) }
                Text(label).font(.system(size: 13, weight: .medium))
                Spacer(minLength: 8)
                control()
            }
            .frame(height: 42)
            if !last { Rectangle().fill(Color.primary.opacity(0.07)).frame(height: 1).padding(.leading, 26) }
        }
    }
}

private struct SuggestChip: View {
    let s: WhenChoice
    let on: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if s.detected { Glyph(g: .sparkle, size: 12, color: Palette.blue) }
                Text(s.label).font(.system(size: 12.5, weight: .medium)).foregroundStyle(s.detected || on ? Palette.blue : Palette.ink)
            }
            .padding(.horizontal, 12).frame(height: 28)
            .background(Capsule().fill(s.detected || on ? Palette.blue.opacity(0.13) : Color.primary.opacity(0.06)))
            .overlay(Capsule().stroke(on ? Palette.blue : Color.clear, lineWidth: 1))
            .contentShape(Capsule())
        }
        .buttonStyle(PressStyle())
    }
}

/// A month of days, starting on the Mac's own first day of the week. Clicking the month's name opens the months and
/// years, so a far-off birthday takes three clicks. Changing the day keeps the time.
struct MonthPicker: View {
    @Binding var day: Date
    var picked: () -> Void = {}
    @Local private var shown: Date? = nil
    @Local private var months = false

    private let cal = Calendar.current
    private var month: Date { cal.dateInterval(of: .month, for: shown ?? day)?.start ?? day }

    private func pick(_ d: Date) {
        let t = cal.dateComponents([.hour, .minute], from: day)
        day = cal.date(bySettingHour: t.hour ?? 9, minute: t.minute ?? 0, second: 0, of: d) ?? d
        shown = nil
        picked()
    }
    private func move(_ n: Int) { shown = cal.date(byAdding: months ? .year : .month, value: n, to: month) }

    private func arrow(_ g: G, _ n: Int) -> some View {
        Button(action: { move(n) }) { Glyph(g: g, size: 14, color: Palette.ink).frame(width: 28, height: 28).contentShape(Rectangle()) }.buttonStyle(PressStyle())
    }

    private func quick(_ t: String, _ n: Int) -> some View {
        let d = cal.date(byAdding: .day, value: n, to: Date()) ?? Date()
        let on = cal.isDate(d, inSameDayAs: day)
        return Button(action: { pick(d) }) {
            Text(t).font(.system(size: 11.5, weight: .medium)).foregroundStyle(on ? Palette.blue : Palette.ink)
                .frame(maxWidth: .infinity).frame(height: 26)
                .background(Capsule().fill(on ? Palette.blue.opacity(0.14) : Color.primary.opacity(0.06))).contentShape(Capsule())
        }
        .buttonStyle(PressStyle())
    }

    var body: some View {
        VStack(spacing: 6) {
            HStack(spacing: 6) { quick("Today", 0); quick("Tomorrow", 1); quick("Next week", 7) }.padding(.bottom, 2)
            HStack(spacing: 2) {
                Button(action: { months.toggle() }) {
                    HStack(spacing: 5) {
                        Text(Dates.format(months ? "yyyy" : "LLLLyyyy", month)).font(.system(size: 14, weight: .semibold))
                        Glyph(g: .chevR, size: 10, color: Palette.blue).rotationEffect(.degrees(months ? -90 : 90))
                    }
                    .padding(.leading, 6).frame(height: 28).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Spacer()
                arrow(.chevL, -1)
                arrow(.chevR, 1)
            }
            if months {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 3), spacing: 8) {
                    ForEach(0..<12, id: \.self) { k in
                        let m = cal.date(byAdding: .month, value: k, to: cal.dateInterval(of: .year, for: month)?.start ?? month) ?? month
                        let on = cal.isDate(m, equalTo: day, toGranularity: .month)
                        Button(action: { shown = m; months = false }) {
                            Text(Dates.format("LLL", m)).font(.system(size: 13, weight: .medium)).foregroundStyle(on ? Color.white : Palette.ink)
                                .frame(maxWidth: .infinity).frame(height: 40)
                                .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(on ? Palette.blue : Color.primary.opacity(0.05))).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .frame(height: 210, alignment: .top)
            } else {
                let lead = (cal.component(.weekday, from: month) - cal.firstWeekday + 7) % 7
                let count = cal.range(of: .day, in: .month, for: month)?.count ?? 30
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        ForEach(0..<7, id: \.self) { k in
                            Text(cal.veryShortStandaloneWeekdaySymbols[(cal.firstWeekday - 1 + k) % 7]).font(.system(size: 10.5, weight: .semibold)).foregroundStyle(Mac.muted).frame(maxWidth: .infinity)
                        }
                    }
                    .frame(height: 18)
                    // Always six rows, so the window does not jump from month to month.
                    ForEach(0..<6, id: \.self) { row in
                        HStack(spacing: 0) {
                            ForEach(0..<7, id: \.self) { col in
                                let n = row * 7 + col - lead
                                if n >= 0 && n < count { cell(cal.date(byAdding: .day, value: n, to: month) ?? month, n + 1) }
                                else { Color.clear.frame(maxWidth: .infinity).frame(height: 32) }
                            }
                        }
                    }
                }
                .frame(height: 210)
            }
        }
    }

    private func cell(_ d: Date, _ n: Int) -> some View {
        let on = cal.isDate(d, inSameDayAs: day), today = cal.isDateInToday(d)
        let past = d < cal.startOfDay(for: Date())
        return Button(action: { pick(d) }) {
            Text("\(n)").font(.system(size: 13, weight: on || today ? .semibold : .regular))
                .foregroundStyle(on ? Color.white : today ? Palette.blue : past ? Mac.muted.opacity(0.6) : Palette.ink)
                .frame(width: 29, height: 29).background(Circle().fill(on ? Palette.blue : today ? Palette.blue.opacity(0.15) : Color.clear))
                .frame(maxWidth: .infinity).frame(height: 32).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
