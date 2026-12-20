import Foundation
var fails = 0
func show(_ e: Ed) -> String { let t = e.text; return t.sub(0, e.lo) + "[" + (e.caret ? "]" : t.sub(e.lo, e.hi) + "]") + t.sub(e.hi, t.n) }
func check(_ name: String, _ got: Ed, _ want: String) {
    let g = show(got)
    if g != want { fails += 1; print("FAIL \(name)\n  got:  \(g.replacingOccurrences(of: "\n", with: "⏎"))\n  want: \(want.replacingOccurrences(of: "\n", with: "⏎"))") } else { print("ok   \(name)") }
}
func type(_ before: Ed, _ ch: String) -> Ed { let t = before.text; return mdInput(before, Ed(t.sub(0, before.a) + ch + t.sub(before.a, t.n), before.a + 1)) }
func back(_ before: Ed) -> Ed { let t = before.text; return mdInput(before, Ed(t.sub(0, before.a - 1) + t.sub(before.a, t.n), before.a - 1)) }
let t1 = "- [ ] buy milk"
check("toggleCheck", toggleCheck(Ed(t1, 8), 0), "- [x] bu[]y milk")
check("check from para", setBlock(Ed("hello", 2), .check), "- [ ] he[]llo")
check("check toggle off", setBlock(Ed("- [ ] hello", 8), .check), "he[]llo")
check("bullet->check", setBlock(Ed("- hello", 4), .check), "- [ ] he[]llo")
check("h1", setBlock(Ed("hello", 0), .h1), "# []hello")
check("number multi", setBlock(Ed("a\nb\nc", 0, 5), .number), "1. [a\n2. b\n3. c]")
check("bullet multi off", setBlock(Ed("- a\n- b", 2, 7), .bullet), "[a\nb]")
check("bold word", toggleInline(Ed("hello world", 2), .bold), "**he[]llo** world")
check("bold unwrap caret", toggleInline(Ed("**hello** world", 4), .bold), "he[]llo world")
check("bold sel", toggleInline(Ed("hello world", 0, 5), .bold), "**[hello]** world")
check("bold sel unwrap", toggleInline(Ed("**hello** world", 2, 7), .bold), "[hello] world")
check("bold sel incl markers", toggleInline(Ed("**hello** world", 0, 9), .bold), "[hello] world")
check("italic word", toggleInline(Ed("hello", 5), .italic), "*hello[]*")
check("empty run", toggleInline(Ed("a ", 2), .bold), "a **[]**")
check("multi-line bold", toggleInline(Ed("- [ ] one\n- [ ] two", 6, 19), .bold), "- [ ] **[one**\n- [ ] **two]**")
check("underline", toggleInline(Ed("hi", 0, 2), .underline), "<u>[hi]</u>")
check("code inline word", toggleCode(Ed("run ls now", 5)), "run `l[]s` now")
check("code block multi", toggleCode(Ed("a\nb", 0, 3)), "```\n[a\nb]\n```\n")
check("code unwrap", toggleCode(Ed("x\n```\na\nb\n```\ny", 7)), "x\na[]\nb\ny")
check("divider", insertDivider(Ed("abc", 1)), "abc\n---\n[]")
check("block at end gets line", toggleCode(Ed("", 0)), "```\n[]\n```\n")
check("leave block", type(Ed("```\nx\n\n```", 6), "\n"), "```\nx\n```\n[]")
check("leave block mid", type(Ed("```\nx\n\n```\nmore", 6), "\n"), "```\nx\n```\n[]more")
check("type after fence", type(Ed("```\nx\n```", 9), "a"), "```\nx\n```\na[]")
check("enter continues", type(Ed("- [x] milk", 10), "\n"), "- [x] milk\n- [ ] []")
check("enter empty ends", type(Ed("- [ ] milk\n- [ ] ", 17), "\n"), "- [ ] milk\n[]")
check("enter number", type(Ed("1. a", 4), "\n"), "1. a\n2. []")
check("enter at item start", type(Ed("- [ ] milk", 6), "\n"), "- [ ] \n- [ ] []milk")
check("enter split", type(Ed("- ab", 3), "\n"), "- a\n- []b")
check("enter nested empty outdents", type(Ed("  - ", 4), "\n"), "- []")
check("enter quote", type(Ed("> hi", 4), "\n"), "> hi\n> []")
check("enter heading start", type(Ed("# Title", 2), "\n"), "\n# []Title")
check("enter code indent", type(Ed("```\n  x\n```", 7), "\n"), "```\n  x\n  []\n```")
check("backspace marker", back(Ed("- [ ] milk", 6)), "[]milk")
check("backspace nested", back(Ed("  - milk", 4)), "- []milk")
check("backspace heading", back(Ed("## T", 3)), "[]T")
check("shortcut []", type(Ed("[]", 2), " "), "- [ ] []")
check("snap", mdInput(Ed("- [ ] a", 7), Ed("- [ ] a", 2)), "- [ ] []a")
check("snap left", mdInput(Ed("a\n- b", 4), Ed("a\n- b", 3)), "a[]\n- b")
check("emoji bold", toggleInline(Ed("😀 hi", 3), .bold), "😀 **[]hi**")
check("emoji check", toggleCheck(Ed("- [ ] 😀", 8), 0), "- [x] 😀[]")
print(listNumbers(parseMd("1. a\n1. b\n  1. c\n1. d")).sorted { $0.key < $1.key })
print(fails == 0 ? "ALL PASS" : "\(fails) FAILED")
if fails > 0 { exit(1) }
