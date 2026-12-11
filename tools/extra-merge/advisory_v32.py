"""Read-only, digest-bound review advice. No tree assembly or approval authority."""
import hashlib
import json
import re
from collections import defaultdict

SHA = re.compile(r"[0-9a-f]{40}\Z")
ROLES = {"base", "upstream", "extra"}
MODES = {"100644", "100755", "120000", "160000"}
EDGE_TYPES = {"source-set-pair", "producer-consumer", "shared-hook", "resource", "test", "release-contract"}


def digest(value):
    return hashlib.sha256((json.dumps(value, sort_keys=True, ensure_ascii=True,
                                      separators=(",", ":")) + "\n").encode()).hexdigest()


def path_ok(path):
    if (not isinstance(path, str) or "\\" in path or
            any(ord(c) < 32 or ord(c) == 127 for c in path) or
            any(p.lower() in ("", ".", "..", ".git") for p in path.split("/"))):
        raise ValueError("invalid path")
    return path


def object_ok(obj):
    if obj is not None and (not isinstance(obj, list) or len(obj) != 2 or
                            obj[0] not in MODES or not isinstance(obj[1], str) or not SHA.fullmatch(obj[1])):
        raise ValueError("invalid tree object")
    return obj


def format_hint(before, after, same_regular_mode):
    """Only exact bytes or trailing LF blank lines; never semantic equivalence."""
    if not same_regular_mode or not isinstance(before, bytes) or not isinstance(after, bytes):
        return "unknown"
    if before == after:
        return "exact-bytes"
    try:
        before.decode("utf-8", errors="strict")
        after.decode("utf-8", errors="strict")
    except UnicodeDecodeError:
        return "unknown"
    if b"\0" in before or b"\0" in after or b"\r" in before or b"\r" in after:
        return "unknown"
    if (before.endswith(b"\n") and after.endswith(b"\n") and
            before.rstrip(b"\n") and before.rstrip(b"\n") == after.rstrip(b"\n")):
        return "terminal-blank-lines-only-review"
    return "unknown"


def advise(plan, trees, request):
    """Three pinned trees and explicit sanitized edges only; never accepts target."""
    if set(plan.get("pins", {})) != ROLES or set(trees) != ROLES or plan.get("approval") != "required":
        raise ValueError("target-free review plan required")
    pins = plan["pins"]
    if any(not isinstance(v, str) or not SHA.fullmatch(v) for v in pins.values()):
        raise ValueError("invalid pin")
    if set(request) != {"schema", "plan_sha256", "edges", "debt"} or request["schema"] != 1 or request["plan_sha256"] != digest(plan):
        raise ValueError("stale or unsupported advisory request")
    for t in trees.values():
        for p, obj in t.items():
            path_ok(p)
            if object_ok(obj) is None:
                raise ValueError("tree entries cannot be absent")
    universe = set().union(*(set(t) for t in trees.values()))
    rows = {}
    for r in plan["rows"]:
        p = path_ok(r["path"])
        if p in rows or r["objects"] != {k: trees[k].get(p) for k in ROLES} or r.get("review") != "required":
            raise ValueError("inconsistent review row")
        rows[p] = r
    changed = {p for p in universe if len({tuple(t[p]) if p in t else None for t in trees.values()}) > 1}
    additional = plan.get("additional", [])
    if not isinstance(additional, list):
        raise ValueError("invalid additional paths")
    additional_set = {path_ok(p) for p in additional}
    if len(additional_set) != len(additional) or additional_set & changed:
        raise ValueError("duplicate or already changed additional path")
    if set(rows) != changed | additional_set:
        raise ValueError("incomplete or unadmitted plan rows")
    upstream_changed = {p for p in universe if trees["base"].get(p) != trees["upstream"].get(p)}
    graph = defaultdict(set)
    edges = set()

    def link(a, b, kind):
        a, b = sorted((path_ok(a), path_ok(b)))
        if a == b:
            raise ValueError("self edge")
        edges.add((a, b, kind))
        graph[a].add(b)
        graph[b].add(a)

    for e in request["edges"]:
        if set(e) != {"a", "b", "kind"} or e["kind"] not in EDGE_TYPES:
            raise ValueError("invalid dependency edge")
        link(e["a"], e["b"], e["kind"])
    for role in ("upstream", "extra"):
        old, new = trees["base"], trees[role]
        removed, added = defaultdict(list), defaultdict(list)
        for p in old.keys() - new.keys():
            removed[tuple(old[p])].append(p)
        for p in new.keys() - old.keys():
            added[tuple(new[p])].append(p)
        exact = set()
        for obj in removed.keys() & added.keys():
            if len(removed[obj]) == len(added[obj]) == 1:
                a, b = removed[obj][0], added[obj][0]
                link(a, b, "exact-move-" + role)
                exact.update((a, b))
        # Same-basename move candidates are hints, never inferred rename identity.
        by_name_old, by_name_new = defaultdict(list), defaultdict(list)
        for p in old.keys() - new.keys() - exact:
            by_name_old[p.rsplit("/", 1)[-1]].append(p)
        for p in new.keys() - old.keys() - exact:
            by_name_new[p.rsplit("/", 1)[-1]].append(p)
        for name in by_name_old.keys() & by_name_new.keys():
            aa, bb = by_name_old[name], by_name_new[name]
            # Star connection groups ambiguous candidates without quadratic edges.
            anchor = min(aa + bb)
            kind = "move-candidate-" + role if len(aa) == len(bb) == 1 else "ambiguous-move-" + role
            for p in aa + bb:
                if p != anchor:
                    link(anchor, p, kind)
    debt = request["debt"]
    if set(debt) != {"base", "extra", "entries"} or debt["base"] != pins["base"] or debt["extra"] != pins["extra"]:
        raise ValueError("stale debt register")
    debt_paths = {}
    for e in debt["entries"]:
        if set(e) != {"path", "base_object", "extra_object", "kind"}:
            raise ValueError("unsupported debt entry")
        p = path_ok(e["path"])
        base, extra = object_ok(e["base_object"]), object_ok(e["extra_object"])
        kind = "omitted-addition" if extra is None else "retained-deletion" if base is None else "retained-difference"
        if p in debt_paths or base == extra or base != trees["base"].get(p) or extra != trees["extra"].get(p) or e["kind"] != kind:
            raise ValueError("inconsistent debt entry")
        debt_paths[p] = kind
    groups, seen = [], set()
    for seed in sorted(set(rows) | set(graph) | set(debt_paths)):
        if seed in seen:
            continue
        component, todo = set(), [seed]
        while todo:
            p = todo.pop()
            if p in component:
                continue
            component.add(p)
            todo.extend(graph[p] - component)
        seen.update(component)
        admitted = sorted(component & rows.keys())
        context = sorted((component - rows.keys()) & universe)
        missing = sorted(component - universe - rows.keys())
        debts = sorted(component & debt_paths.keys())
        if not admitted and not debts:
            continue
        triggers = sorted(component & upstream_changed)
        protected = any(rows[p]["protected"] for p in admitted)
        groups.append(dict(paths=admitted, context=context, missing=missing,
                           debt=[dict(path=p, kind=debt_paths[p], upstream_changed=p in upstream_changed,
                                      linked_upstream_change=any(t != p for t in triggers)) for p in debts],
                           upstream_changes=triggers,
                           queue="protected" if protected or missing or debts else "coupled" if len(component)>1 else "single-review",
                           review="required"))
    return dict(schema=1, plan_sha256=digest(plan), request_sha256=digest(request),
                trees_sha256=digest(trees),
                review="required", groups=groups,
                edges=[dict(a=a, b=b, kind=k) for a,b,k in sorted(edges)],
                admitted_count=len(rows), approval="not-implied")
