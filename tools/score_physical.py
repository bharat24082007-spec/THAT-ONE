"""Score a completed physical-device CSV. Keep the filled manifest and clips local."""

import argparse
import csv
import math


def nonnegative(row, field):
    value = int(row[field])
    if value < 0:
        raise ValueError(f"{row['clip_id']}: {field} must be nonnegative")
    return value


def proportion(label, numerator, denominator, minimum):
    if not denominator:
        print(f"{label}  PENDING (no applicable held-out trials)")
        return
    result = "PASS" if numerator / denominator >= minimum else "FAIL"
    print(f"{label}  {result} ({numerator}/{denominator}, {numerator / denominator:.1%})")


def score(rows):
    seen = set()
    independent = set()
    negative_trials = 0
    false_negative_trials = 0
    visible = localized = markers = 0
    reacquisition_trials = reacquired = 0
    other = 0
    for row in rows:
        clip = row["clip_id"]
        group = row["independence_group"]
        if not clip or clip in seen or not group:
            raise ValueError("Each row requires a unique clip ID and an independence group")
        seen.add(clip)
        partition, case = row["partition"], row["case_class"]
        if partition not in {"heldout", "development", "repeat", "unscorable"}:
            raise ValueError(f"{clip}: unknown partition")
        if case not in {"supported_positive", "stress_positive", "detectable_negative", "indistinguishable"}:
            raise ValueError(f"{clip}: unknown case class")
        if partition != "heldout":
            other += 1
            continue
        if group in independent:
            raise ValueError(f"{clip}: independence group already scored. Mark repeat takes as repeat")
        independent.add(group)
        frames = nonnegative(row, "visible_frames")
        hits = nonnegative(row, "correct_localizations")
        good = nonnegative(row, "correct_marker_frames")
        wrong = nonnegative(row, "incorrect_marker_frames")
        if max(hits, good) > frames:
            raise ValueError(f"{clip}: correct counts exceed visible frames")
        if row["reacquisition_applicable"] not in {"yes", "no"}:
            raise ValueError(f"{clip}: enter yes or no for reacquisition_applicable")
        if case == "detectable_negative":
            if frames:
                raise ValueError(f"{clip}: use a fully negative clip for the negative gate")
            negative_trials += 1
            false_negative_trials += wrong > 0
        if case == "supported_positive":
            if not frames:
                raise ValueError(f"{clip}: supported positive clip has no visible frames")
            visible += frames
            localized += hits
            markers += good
            if row["reacquisition_applicable"] == "yes":
                reacquisition_trials += 1
                if row["reacquired_ms"]:
                    delay = float(row["reacquired_ms"])
                    if not math.isfinite(delay) or delay < 0:
                        raise ValueError(f"{clip}: enter a nonnegative finite delay")
                    reacquired += delay <= 500
        if case in {"indistinguishable", "stress_positive"}:
            print(f"Separate case {clip} ({case})  {wrong} incorrect marker frames")

    negative_result = "FAIL" if false_negative_trials else "PASS" if negative_trials >= 300 else "PENDING"
    print(f"Detectable negative clips  {negative_result} ({false_negative_trials}/{negative_trials} with a false highlight, minimum 300)")
    proportion("Supported localization", localized, visible, 0.90)
    proportion("Supported correct marker uptime", markers, visible, 0.70)
    proportion("Supported reacquisition within 500 ms", reacquired, reacquisition_trials, 0.90)
    print(f"Development, repeat or unscorable clips outside gate denominators  {other}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv")
    args = parser.parse_args()
    with open(args.csv, newline="", encoding="utf-8-sig") as source:
        score(csv.DictReader(source))


if __name__ == "__main__":
    main()
