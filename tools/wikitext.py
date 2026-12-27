"""Small wikitext helpers shared by the dataset scripts."""
import re

_LINK = re.compile(r"\[\[(?:[^|\[\]]*\|)?([^\[\]]*)\]\]")
_TPL = re.compile(r"\{\{([^{}]*)\}\}")
# Templates whose visible text is not simply their first argument.
_DROP = {"history", "cs", "csb", "outdated", "see also", "main", "anchor", "clear", "reflist", "citation needed", "verify"}


def _tpl(m):
    parts = [p.strip() for p in m.group(1).split("|")]
    name, args = parts[0].lower(), [p for p in parts[1:] if not re.match(r"^[a-z_]+\s*=", p)]
    if name in _DROP:
        return ""
    if not args:
        return parts[0]
    if name in ("skl", "skill", "stier"):
        return " ".join(args)
    if name in ("abbr", "color", "mctxt") and name != "abbr" and len(args) > 1:
        return args[-1]
    return args[0]


def clean(s):
    s = re.sub(r"<!--.*?-->|<ref.*?(?:/>|</ref>)", "", s, flags=re.S)
    s = re.sub(r"\[\[(?:File|Image):[^\[\]]*(?:\[\[[^\]]*\]\][^\[\]]*)*\]\]", "", s)
    s = re.sub(r"<br\s*/?>", "\n", s)
    s = s.replace("{{!}}", "|").replace("&nbsp;", " ")
    for _ in range(8):
        n = _TPL.sub(_tpl, _LINK.sub(r"\1", s))
        if n == s:
            break
        s = n
    s = re.sub(r"<[^>]+>|'''?", "", s)
    s = re.sub(r"&[0-9a-fk-or]", "", s)
    return re.sub(r"[ \t]+", " ", s).strip()


def tables(text):
    """Yield every wikitable as a list of rows; rowspan/colspan are expanded; cells are raw wikitext."""
    for m in re.finditer(r"^\s*\{\|(.*?)(?:^\s*\|\}|\Z)", text, flags=re.S | re.M):
        rows, carry = [], {}
        for chunk in re.split(r"^\s*\|-.*$", "\n".join(m.group(1).split("\n")[1:]), flags=re.M):
            cells = []
            for line in chunk.split("\n"):
                if re.match(r"\s*[|!](?![}\]])", line) and not line.lstrip().startswith("|+"):
                    head = line.lstrip()[0]
                    body = line.lstrip()[1:]
                    for c in _split(body, "||", "!!" if head == "!" else None):
                        cells.append(c)
                elif cells:
                    cells[-1] += "\n" + line
            if not cells:
                continue
            row, col = [], 0
            queue = [_attrs(c) for c in cells]
            while queue or col in carry:
                if col in carry:
                    n, v = carry.pop(col)
                    row.append(v)
                    if n > 1:
                        carry.setdefault("next", {})[col] = (n - 1, v)
                    col += 1
                    continue
                rs, cs, v = queue.pop(0)
                for _ in range(cs):
                    row.append(v)
                    if rs > 1:
                        carry.setdefault("next", {})[col] = (rs - 1, v)
                    col += 1
            nxt = carry.pop("next", {})
            nxt.update({k: v for k, v in carry.items()})
            carry = nxt
            rows.append(row)
        yield rows


def _split(s, *seps):
    out, depth, cur, i = [], 0, "", 0
    while i < len(s):
        two = s[i:i + 2]
        if two in ("{{", "[["):
            depth += 1; cur += two; i += 2; continue
        if two in ("}}", "]]"):
            depth -= 1; cur += two; i += 2; continue
        if depth <= 0 and two in seps:
            out.append(cur); cur = ""; i += 2; continue
        cur += s[i]; i += 1
    return out + [cur]


def _attrs(c):
    rs = cs = 1
    parts = _split1(c)
    if parts and re.search(r"\w+\s*=", parts[0]):
        m = re.search(r'rowspan\s*=\s*"?(\d+)', parts[0]); rs = int(m.group(1)) if m else 1
        m = re.search(r'colspan\s*=\s*"?(\d+)', parts[0]); cs = int(m.group(1)) if m else 1
        c = parts[1]
    elif parts and parts[0].strip() == "":
        c = parts[1]
    return rs, cs, c.strip()


def _split1(c):
    depth = 0
    for i in range(len(c)):
        if c[i:i + 2] in ("{{", "[["): depth += 1
        elif c[i:i + 2] in ("}}", "]]"): depth -= 1
        elif c[i] == "|" and depth <= 0:
            return c[:i], c[i + 1:]
    return None
