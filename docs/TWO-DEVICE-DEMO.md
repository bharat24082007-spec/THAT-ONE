# Two-person demonstration

## Offline demonstration

Use the experimental APK, a textured carton or printed label, and a rear-camera Android phone. The organizer captures the scene. The other person selects a distinct corner on the saved photo on that phone. Tap **Find point** and aim at the original scene. Show **Compare photo** when the scene is hard to align. In Compare, the rings on the saved overview and close-up guide the person holding the phone. **Try automatic** starts automatic checking again.

## USB rehearsal with two devices

1. Connect two authorized Android test devices to a trusted workstation. Start the [loopback service](PRIVATE-EXCHANGE.md), install the isolated rehearsal APK on the sender, and forward port 8347 from both devices with `adb -s <serial> reverse tcp:8347 tcp:8347`.
2. On the sender, capture a purpose-built test photo and tap **Share photo**. Read the consent screen and enter the setup key from the workstation. Send the recipient the full link privately. The recipient opens it in the second device's browser. A workstation browser can stand in during practice.
3. The recipient taps the photo, checks the ring, adjusts the point if needed, and taps **Confirm point**. With a keyboard, move focus to the photo, press Enter to select its center, then use the arrow keys to adjust the point. Tab to the confirmation button and activate it. Check that the page says **Point sent**.
4. The sender waits for **Point received**, then taps **Find point**. If Android asks for a clearer detail, choose a better-lit point with visible texture. The confirmation proves the point reached the saved image. Observe camera matching separately.
5. Turn off the link and delete the saved photo. Stop the service and remove the two ADB reverse mappings. Use a fresh synthetic link for each rehearsal.

## Independently connected phones

Use the [private HTTPS pilot checklist](STAGING.md#pilot-deployment-checklist) after the owner approves the host, identity provider, signer and devices. The sender uses the configured Android build and an invited account. The recipient uses an ordinary browser on a second network with approved access to the service. Follow the [controlled two-device test plan](REMOTE-TRANSPORT.md#controlled-two-device-test-plan) for interruption and deletion. USB forwarding exercises the same journey with a workstation in the middle.
