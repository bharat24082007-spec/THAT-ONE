"""Summarize labeled shelf benchmark rows. Run with one or more split CSV files."""

import argparse
import csv
import math
import statistics
from collections import defaultdict


def coordinate(row, name):
    x, y = row[f"{name}_x"], row[f"{name}_y"]
    return (float(x) * 640, float(y) * 480) if x and y else None


def p95(values):
    return f"{sorted(values)[math.ceil(0.95 * len(values)) - 1]:.2f}" if values else "—"


def median(values):
    return f"{statistics.median(values):.2f}" if values else "—"


def summarize(clips):
    positive = localized = rejected = frames = correct = false = negative_clips = false_clips = 0
    unobservable = unobservable_frames = 0
    errors, jitter, latency, reacquisitions = [], [], [], []
    reacquire_clips = 0
    for clip in clips:
        clip.sort(key=lambda row: int(row["frame"]))
        frames += len(clip)
        assert [int(row["frame"]) for row in clip] == list(range(len(clip)))
        expected = 13 if clip[0]["clip"] == "Reacquire" else 12 if clip[0]["split"] == "phase2-heldout" else 6
        assert len(clip) == expected
        fully_negative = all(row["negative"] == "detectable" for row in clip)
        negative_clips += fully_negative
        if fully_negative:
            false_clips += any(coordinate(row, "marker") for row in clip)
        reacquiring = clip[0]["clip"] == "Reacquire"
        reacquire_clips += reacquiring
        previous = None
        reacquired = False
        for row in clip:
            truth, match, marker = (coordinate(row, name) for name in ("truth", "match", "marker"))
            latency.append(int(row["matcher_us"]) / 1000)
            rejected += match is None
            if row["negative"] == "indistinguishable":
                unobservable_frames += 1
                unobservable += marker is not None
                continue
            positive += truth is not None
            localized += bool(truth and match and math.dist(truth, match) <= 8)
            good_marker = bool(truth and marker and math.dist(truth, marker) <= 8)
            correct += good_marker
            false += marker is not None and not good_marker
            if good_marker:
                errors.append(math.dist(marker, truth))
                residual = tuple(a - b for a, b in zip(marker, truth))
                if previous is not None:
                    jitter.append(math.dist(residual, previous))
                previous = residual
                index = int(row["frame"])
                if reacquiring and not reacquired and index >= 8:
                    reacquired = True
                    reacquisitions.append((index - 8) * 100)
            else:
                previous = None
    return [
        f"{localized}/{positive}", f"{correct}/{positive}", f"{false}/{frames - unobservable_frames}",
        f"{rejected}/{frames}", f"{false_clips}/{negative_clips}", f"{unobservable}/{unobservable_frames}",
        p95(errors), p95(jitter), f"{len(reacquisitions)}/{reacquire_clips}", median(reacquisitions),
        median(latency), p95(latency),
    ]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", nargs="+")
    parser.add_argument("--by-case", action="store_true")
    args = parser.parse_args()
    groups = defaultdict(lambda: defaultdict(list))
    for path in args.csv:
        with open(path, newline="", encoding="utf-8-sig") as source:
            for row in csv.DictReader(source):
                group = (row["split"], row["method"])
                if args.by_case:
                    group += (row["clip"],)
                groups[group][(row["scene"], row["clip"])].append(row)
    headings = ["Split", "Method"] + (["Case"] if args.by_case else []) + [
        "Localizations", "Correct uptime", "Wrong marker frames", "Rejected", "Negative clips with a marker",
        "Identical markers", "Error p95 px", "Jitter p95 px", "Reacquired", "Reacquire p50 ms",
        "Matcher p50 ms", "Matcher p95 ms",
    ]
    print("| " + " | ".join(headings) + " |")
    print("| " + " | ".join("---" for _ in headings) + " |")
    for group, clips in groups.items():
        print("| " + " | ".join((*group, *summarize(clips.values()))) + " |")


if __name__ == "__main__":
    main()
