# Ten-minute rear-camera smoke test

Use one authorized Android phone, the [experimental APK](https://github.com/bharat24082007-spec/THAT-ONE/releases/tag/v0.4.0-dev), a shelf, books, two similar boxes or bottles, tape, and a lamp. Keep footage and detailed device logs local. The [reliability protocol](PHYSICAL-TEST.md) uses independently assembled scenes and takes longer.

Make two visually identical cartons by attaching copies of the same textured printed label. Make a third with a visible change to one line or corner. Place two objects on different shelf levels and put books or a bottle near the selected carton. Label the backs so the operator can record physical identity without leaking the answer into the camera view.

| Time | Action | Record |
| --- | --- | --- |
| 0–2 min | Verify the downloaded SHA-256, install, open, and grant camera access. Capture the shelf, tap a printed corner and enter live view. | Phone model and Android version, whether the capture is upright, whether the marker agrees with the chosen point. |
| 2–4 min | Move slowly closer and sideways, then tilt obliquely. Switch between lamplight and dimmer lighting and wait for focus. | Visible lag, focus hunts, misplaced markers, or loss of otherwise visible targets. |
| 4–6 min | Cover the point for two seconds, uncover it, and repeat with a book covering only part of the label. When the marker is lost, open **Compare photo** to line up the view and return with **Try automatic**. | Whether the marker hides promptly and returns in the right place. Separately verify that the comparison rings are on the saved images and that automatic tracking rechecks the scene after returning. |
| 6–8 min | Remove the original, put the duplicate at a different location, then try the altered label. Finally substitute an identical object in the same position and record that case separately. | Any false highlight in the detectable cases, and what the app did in the visually indistinguishable case. |
| 8–10 min | Background and reopen the camera. Force-stop and relaunch the app. Delete the photo and restart again. | Whether camera processing resumes, the photo and point restore, and deletion persists. |

Stop and record a problem if the marker points at the wrong object. Save the order of operations and report it even if a repeat passes. This smoke test is a workflow check. Start a new manifest and use the [comprehensive protocol](PHYSICAL-TEST.md) for qualification.
