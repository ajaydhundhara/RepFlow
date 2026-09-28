#!/usr/bin/env python3
"""Summarize sanitized RepFlowTiming observations. Input must be from a designated run.
This reports samples only; it cannot certify a 30-minute hardware run or absence of interruptions.
"""
import argparse
import json
import math
from pathlib import Path
import re

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("trace", type=Path)
    args = p.parse_args()
    normal, interrupted, acks = [], [], 0
    timed = {"HOLD", "REP_GAP", "SET_REST", "EXERCISE_REST", "PREPARE_EXERCISE", "RESUME_COUNTDOWN"}
    for line in args.trace.read_text().splitlines():
        fields = dict(re.findall(r"(\w+)=([^\s]+)", line))
        if fields.get("event") == "ack": acks += 1
        if fields.get("event") != "observation" or fields.get("phase") not in timed: continue
        latency = int(fields["latenessMs"])
        (interrupted if fields.get("interrupted") == "true" or latency > 2000 else normal).append(latency)
    normal.sort()
    p95 = normal[math.ceil(.95 * len(normal)) - 1] if normal else None
    print(json.dumps({"uninterrupted_boundary_samples": len(normal), "p95_lateness_ms": p95,
        "sample_target_met": p95 <= 250 if p95 is not None else None,
        "interruption_samples": interrupted, "acknowledgements": acks,
        "physical_30_minute_gate": "Requires separately recorded device/run evidence"}, indent=2))
if __name__ == "__main__": main()
