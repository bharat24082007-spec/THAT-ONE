# Known limitations and Phase 1 recommendations

## Known limitations

- A homography projects a 2D point. Translation across depth, non-planar objects, and articulated or independently moving objects can break the projective model. A rearranged object may lack enough supporting features within the fitted neighborhood.
- Instance identity is unobservable from pixels alone when a substitute looks identical at the same pose. Visually similar replacements, repeated texture, background motion, and partial occlusion can also cause errors or conservative rejection.
- Flat, glossy, transparent, saturated, blurry, or very small targets may offer too little texture. The patch requires a margin around the selected point, and a selection outside the live crop is hidden.
- The app uses one reference image, one point, one rear camera, and independent per-frame alignment. Large jumps require fresh confirmation. Misses can flicker the overlay under marginal conditions.
- Camera alignment, startup, focus, runtime, and thermals have no physical-device results at this checkpoint. The emulator’s camera has rendered frames and different performance characteristics.
- The reference and selection are an in-memory session. Browser participation, link expiry, and transport belong to a later phase.

## Phase 1 evaluation

1. Record reproducible camera clips using layered 3D scenes, rigid planar targets, and at least three ARM64 performance classes. Include the lowest supported Android version on available hardware, a 16 KB environment, and multiple rear-camera implementations. Record consent and use purpose-built scenes for publishable fixtures.
2. Annotate point position, visibility, and instance identity per frame. Include distractor pairs, missing/rearranged objects, wrong references, low-texture regions, oblique viewing, motion blur, lighting, and occlusion. Hold out whole scenes and devices during tuning. Add HPatches for geometric stress tests.
3. Compare ORB and SIFT first. Measure XFeat with reciprocal matching on the same clips, then XFeat + LighterGlue or an appropriately licensed LightGlue pairing if needed. Measure correctness, negative clip false-highlight rate, reject rate, marker uptime, reacquisition, jitter, processing/overlay latency, package size, and sustained power. Evaluate optical flow with periodic reference reacquisition and the same safety gates.
4. Use negative clips as the primary reliability gate. As a proposed initial threshold, zero false highlights in at least 300 independent negative clips would put an approximate one-sided 95% binomial upper bound near 1% for the tested clip distribution. Also require usable marker uptime and error on the supported positive cases. Set task-specific thresholds before tuning and revisit them for a broader release.
5. If the physical evidence supports the constrained workflow, design the browser recipient experience around one immutable reference orientation and normalized coordinates. Return the point against the exact reference ID. Define expiry, revocation, consent, upload limits, and photo deletion before implementing temporary sharing.
