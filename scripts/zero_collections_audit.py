import pathlib, re, sys

STRIP_RE = re.compile(
    r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\x27(?:\\.|[^\x27\\])*\x27|//[^\n]*|/\*[\s\S]*?\*/'
)
ALLOW_UTIL_RE = re.compile(
    r'import\s+(?:static\s+)?java\.util\.(?!(?:Scanner|UUID|Locale|Objects|concurrent\.(?:TimeUnit|Executor|Executors|ExecutorService)|regex\.(?:Pattern|Matcher))\s*;)'
)
BANNED_RE = re.compile(
    r'\b(?:'
    r'ArrayList|LinkedList|Vector|Stack|HashSet|TreeSet|LinkedHashSet|EnumSet|SortedSet|NavigableSet|'
    r'HashMap|TreeMap|LinkedHashMap|IdentityHashMap|WeakHashMap|EnumMap|SortedMap|NavigableMap|'
    r'ArrayDeque|PriorityQueue|Hashtable|Properties|Enumeration|Dictionary|BitSet|'
    r'ConcurrentHashMap|CopyOnWriteArrayList|CopyOnWriteArraySet|BlockingQueue|BlockingDeque|'
    r'Collections|Collection|List|Map|Set|Queue|Deque|Iterator|ListIterator|Spliterator|Iterable|'
    r'Comparator|Optional|Stream|IntStream|LongStream|DoubleStream|StreamSupport|Collectors|'
    r'var|Gson|JsonObject|JsonArray|TypeToken|TypeReference|FileReader|FileWriter'
    r')\b'
    r'|java\.util\.\*'
    r'|java\.util\.(?:stream|function|Arrays)\b'
    r'|\bArrays\s*\.'
    r'|\bSystem\.arraycopy\s*\('
    r'\.(?:stream|parallelStream|toList|iterator|listIterator|spliterator|forEach|lines|entrySet|keySet)\s*\('
    r'|\bFiles\.(?:readAllLines|lines|newDirectoryStream|list|walk|find)\s*\('
    r'|\bget(?:Request|Response)Headers\(\)\.(?:get\b|values\s*\(|entrySet\s*\(|keySet\s*\(|size\s*\(|put\s*\(|putAll\s*\()'
    r'|\bnew\s+BigDecimal\s*\(\s*\d'
    r'|\bnew\s+PrintWriter\s*\([^,\n)]+\)'
)


def audit(root="."):
    bad = []
    for p in sorted(pathlib.Path(root, "src").rglob("*.java")):
        code = STRIP_RE.sub(
            lambda m: ('""' if m.group(0)[0] in '"\x27' else '') + "\n" * m.group(0).count("\n"),
            p.read_text(encoding="utf-8"),
        )
        for idx, line in enumerate(code.splitlines(), 1):
            for rx in (ALLOW_UTIL_RE, BANNED_RE):
                for m in rx.finditer(line):
                    bad.append(f"{p}:{idx}: forbidden construct `{m.group(0)}` -> {line.strip()}")
    return bad


if __name__ == "__main__":
    violations = audit(sys.argv[1] if len(sys.argv) > 1 else ".")
    if violations:
        print("\n".join(violations), file=sys.stderr)
        sys.exit(1)
    print("ZERO-COLLECTIONS AUDIT: 0 violations")
