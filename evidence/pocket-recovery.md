# Private match recovery and Android home widget

The Android 16 API 36 emulator ran Ghost Wallet release 0.2.0. Reading the installed APK gave SHA-256 `e45690e4883d544e819083f7de5860a6d8044d32f05a54984b378b060e5c1a5c`. The Android port-forwarding list for reverse connections was empty. These checks used the installed app's controls, the official Fake Wallet, and the Pixel Launcher's widget picker.

| Check | Observed result |
|---|---|
| Restore a completed match | After an Android force-stop and relaunch, **My ghosts** listed one signed private match at a 0.5% threshold, created at 15:39:40 UTC on December 5, 2026. Opening it restored A at 618.2908 USDC, B at 618.3085 USDC and B's lead of 0.017621 USDC. |
| Change one decision | **Race again** opened the 0.5% review. Selecting 1% under **Change the dip threshold** changed B's closing condition on screen and kept A's opening buy at 20 USDC. |
| Decline a message | In Fake Wallet, the test account authorized the Mainnet connection. The wallet displayed **SIGN MESSAGE(S)** with one payload. Selecting **DECLINE** returned to the 1% review with a retry message. **My ghosts** still showed exactly the original 0.5% entry. Reopening it produced the same balance and gap. |
| Add and open a widget | The Pixel Launcher listed **Ghost Wallet · My match** in its widget picker. After adding it to the emulator's home screen, the widget displayed **Ghost B led by 0.017621 USDC**. Tapping it opened the archived match directly and showed the same gap and two balances. |

The wallet's app-identity status read **Verification failed** during this earlier test. That status describes the check linking the APK's certificate to the website. The test account authorized its connection, then deliberately declined the rematch signature. The declined attempt produced no signed match. After the website's MIME type was corrected, Android and the wallet both verified this same APK. [Post-publication wallet test](pocket-domain.md)
