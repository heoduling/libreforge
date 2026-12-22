"""Check recordings from the EcoArmor 2026.27.9 enderite integration fixture."""
import hashlib
import json
import re
import sys
from pathlib import Path

if not __debug__:
    raise RuntimeError("Assertions must be enabled")
root, baseline, release = map(Path, sys.argv[1:])
summary = {}


def read(path):
    return json.loads(path.read_text(encoding="utf8"))


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def trial(name, number, jar):
    folder = root / name / f"trial-{number}"
    assert read(folder / "exit.json") == {"code": 0, "signal": None, "complete": True}
    identity = read(folder / "identity.json")["identity"]
    assert identity.pop("plugins/libreforge.jar") == digest(jar)
    log = (folder / "server.log").read_text(encoding="utf8")
    assert not re.search(r"\[GATEREVIEW\] FAIL|Could not pass event|Exception in thread|OutOfMemoryError", log)
    errors = [line for line in log.splitlines() if " ERROR]" in line]
    if name == "fault":
        assert len(errors) == 1 and "Could not apply a bonus_health change" in errors[0], errors
        assert "injected-health-test-only" in log and "HEALTH_BATCH_CHECKS_PASS" in log
    else:
        assert not errors, errors
    data = read(folder / "observations.json")
    assert data["reloads"] == log.count("Reloaded in ")
    assert all(event["owner"] for event in data["events"])
    assert data["quit"][-1]["size"] == 0
    rows = {case["key"]: case for case in data["cases"]}
    assert len(rows) == len(data["cases"])
    hp = {key: (case["hp"], case["max"]) for key, case in rows.items()}
    summary[f"{name}-{number}"] = {"reloads": data["reloads"], "health": hp}
    return identity, data, rows, hp, log


def natural(name, number, jar, expected):
    identity, data, rows, hp, log = trial(name, number, jar)
    assert data["reloads"] == 3 and data["gc"][0]["stillOld"] == 0
    assert [e["sig"] for e in data["events"]] == ["on enderite false"]
    assert "GATEREVIEW] DAMAGE" not in log
    for key in ("heal", "control", "topUp", "refill", "control2"):
        assert hp[key] == (24, 24)
    phases = {"single", "second", "third"}
    for key in phases | {"after"}:
        assert hp[key] == (expected, 24)
        assert (rows[key]["armor"], rows[key]["tough"]) == (20, 16)
        assert rows[key]["slots"] == rows["control"]["slots"]
    packets = read(root / name / f"trial-{number}" / "sounds.json")
    updates = [(p["phase"], p["payload"]["health"]) for p in packets if p["packet"] == "update_health"]
    assert any(health == 24 for _, health in updates)
    drops = {phase for phase, health in updates if phase in phases and health < 24}
    writes = [line for line in log.splitlines() if "setRealHealth 20.0" in line and "EffectBonusHealth.constrainAttribute" in line]
    assert drops == (phases if expected == 20 else set())
    assert len(writes) == (3 if expected == 20 else 0)
    if expected == 24:
        assert data["special"] and all(x["hp"] == x["max"] == 24 for x in data["special"])
    summary[f"{name}-{number}"].update(lowerPacketsIn=sorted(drops), clampWrites=len(writes), ticks=len(data["special"]))
    return identity


control = natural("control", 2, baseline, 20)
for i in (2, 4):
    assert natural("candidate", i, release, 24) == control

before, old, ref, old_hp, _ = trial("matrixBase", 14, baseline)
after, new, rows, hp, _ = trial("matrixFix", 14, release)
assert before == after and old["events"] == new["events"] and old["changes"] == new["changes"]
assert rows.keys() == ref.keys()
for key in ref:
    for field in ("max", "slots", "armor", "tough", "alive", "modifiers", "events", "absorption"):
        assert ref[key][field] == rows[key][field], (key, field)
for data in (old, new):
    assert len(data["dead"]) == 1 and data["dead"][0]["health"] == 0
    assert data["hits"] == [{"before": 24, "after": 22, "phase": "hit"}] and data["damage"][0]["final"] == 2
assert rows["travel"]["x"] - rows["wear"]["x"] == 4096
assert rows["absorb"]["absorption"] == rows["absorbPrep"]["absorption"] == 4
assert len(new["ctx"]) == 80 and all(x["cleared"] for x in new["ctx"])
expected = {
    "single": (24, 24), "partial": (22.5, 24), "low": (1, 24), "wounded": (16.5, 24),
    "hit": (22, 24), "burst": (24, 24), "buffReload": (28, 28), "unbuff": (24, 24),
    "increase": (24, 28), "decrease": (24, 24), "travel": (24, 24), "bootsOff": (20, 20),
    "rewear": (20, 24), "emptyLow": (12, 20), "rewear2": (12, 24), "emptyFull": (20, 20),
    "noKit": (20, 20), "bothReload": (23, 23), "doubleReload": (27, 27), "oneAgain": (24, 24),
    "hot": (20, 20), "rejoin": (17, 24), "afterDeath": (20, 20), "absorb": (24, 24)
}
for key, want in expected.items():
    assert hp[key] == want, (key, hp[key], want)
assert all(hp[f"repeat{i}"] == (24, 24) for i in range(1, 13))

for name, jar in (("dualBase", baseline), ("dualFix", release)):
    identity, data, rows, hp, _ = trial(name, 20, jar)
    assert data["reloads"] == 11 and len(rows) == 32
    for prefix, values in (("test", (24, 17)), ("other", (13, 23))):
        for i in range(5):
            for player, want in zip("AB", values):
                key = f"{prefix}{i}{player}"
                assert rows[key]["separate"] and hp[key] == (want if jar == release else min(20, want), 24)
    if jar == baseline:
        reference = identity
    else:
        assert reference == identity
        assert len(data["ctx"]) == 32 and all(x["cleared"] for x in data["ctx"])
        assert hp["oneOffB"] == (23, 24) and hp["finalB"] == (20, 20)

_, _, _, hp, _ = trial("fault", 4, release)
assert hp["fault"] == (22, 24) and hp["normalReload"] == (24, 24)
print(json.dumps(summary, indent=2))
