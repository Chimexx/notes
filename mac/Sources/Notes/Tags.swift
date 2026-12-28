/// A note's tags are one line of text, separated by commas. Returns that line with `new` tags added:
/// each tidied the way export writes them, and none twice (whatever its capitals).
func addingTags(_ existing: String, _ new: String) -> String {
    var seen = Set<String>()
    return (existing + "," + new)
        .split(separator: ",")
        .map { tidyTag(String($0)) }
        .filter { !$0.isEmpty && seen.insert($0.lowercased()).inserted }
        .joined(separator: ", ")
}
