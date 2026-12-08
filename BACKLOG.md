# Backlog

Planned work, newest first. Move an item into CHANGELOG.md when it ships.

## Android: scan the pairing QR code inside the app

*Asked for by the owner on 2026-12-08.*

Today the unpaired screen offers only **Paste pairing link**. The phone should be able to scan the QR code from Nextcloud's *Add phone* dialog itself.

**Workaround until then:** scan the QR code with the phone's camera app (GrapheneOS Camera has a QR mode). It opens the `findmydroid://pair?...` link, and that link goes straight into the app's pairing prompt.

**Plan**

- Add a **Scan pairing QR code** button above *Paste pairing link* in `MainActivity`.
- Use an embedded scanner that needs no Google Play services and that F-Droid accepts, for example zxing-android-embedded (Apache-2.0) or CameraX with zxing-cpp.
- Ask for the `CAMERA` permission only when the user taps Scan, never at startup. If permission is refused, fall back to paste.
- Accept only `findmydroid://pair` links. Anything else shows "That is not a Find My Droid pairing code".
- Use the same `confirmPair()` dialog as a tapped or pasted link, so the user still confirms the server host.
- Update the "To pair:" help text, the README phone-setup section and the fastlane description.

**Check before merging**

- Check that `fdroid scanner` reports no non-free dependencies.
- Check that the APK grows only by a reasonable amount.
- Bump versionCode and add a fastlane changelog.
