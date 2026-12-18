"""Summarize a raw ThatOneBench CSV. Uses only the Python standard library."""

import argparse
import csv
import math
import statistics
from collections import defaultdict
from pathlib import Path

ERROR_LIMIT_PX = 8.0


def p95(values):
    ordered = sorted(values)
    return ordered[math.ceil(len(ordered) * 0.95) - 1] if ordered else None


def format_value(value):
    return "—" if value is None else f"{value:.2f}"


def classify(row, present, error):
    if row[present] == "false":
        return "rejected"
    if row["visible"] == "true" and float(row[error]) <= ERROR_LIMIT_PX:
        return "correct"
    return "incorrect"


def residual(row):
    return (
        float(row["marker_x"]) - float(row["truth_x"]),
        float(row["marker_y"]) - float(row["truth_y"]),
    )


def summarize(rows):
    frames = [classify(row, "match", "error_px") for row in rows]
    markers = [classify(row, "marker", "marker_error_px") for row in rows]
    latency = [float(row["matcher_us"]) / 1000 for row in rows]
    clips = defaultdict(list)
    for row in rows:
        clips[row["seed"]].append(row)

    transitions = 0
    jitters = []
    for clip in clips.values():
        clip.sort(key=lambda row: int(row["index"]))
        for before, after in zip(clip, clip[1:]):
            if before["state"] != after["state"]:
                transitions += 1
            if all(classify(row, "marker", "marker_error_px") == "correct" for row in (before, after)):
                jitters.append(math.dist(residual(before), residual(after)))

    errors = [
        float(row["error_px"])
        for row, decision in zip(rows, frames)
        if decision == "correct"
    ]
    return [
        len(rows),
        frames.count("correct"),
        frames.count("incorrect"),
        f'{frames.count("rejected")} ({frames.count("rejected") / len(rows):.0%})',
        markers.count("correct"),
        markers.count("incorrect"),
        transitions,
        format_value(p95(errors)),
        format_value(p95(jitters)),
        format_value(statistics.median(latency)),
        format_value(p95(latency)),
    ]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", type=Path)
    args = parser.parse_args()
    with args.csv.open(encoding="utf-8-sig", newline="") as source:
        rows = list(csv.DictReader(source))
    if not rows or any(row["version"] != "1" for row in rows):
        parser.error("Expected version 1 benchmark rows")
    scenario_rows = defaultdict(list)
    unique = set()
    for row in rows:
        key = (row["scenario"], row["seed"], row["index"])
        if key in unique:
            parser.error(f"Duplicate frame {key}. Extract one benchmark run.")
        unique.add(key)
        scenario_rows[row["scenario"]].append(row)

    def emit(columns):
        print("| " + " | ".join(map(str, columns)) + " |")

    emit(["Scenario", "Frames", "Correct", "Incorrect", "Rejected", "Correct markers", "Incorrect markers",
          "State changes", "Error p95 px", "Jitter p95 px", "p50 ms", "p95 ms"])
    emit(["---"] + ["---:"] * 11)
    for scenario, group in scenario_rows.items():
        emit([scenario, *summarize(group)])


if __name__ == "__main__":
    main()
