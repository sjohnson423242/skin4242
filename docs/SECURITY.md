# How the app protects your account

You sign in on Instagram's own page, inside the app. The sign-in cookie is what an attacker would
want, so most of the rules below are about keeping it on the phone and sending it only to Instagram.

| What could go wrong | What the app does | Where |
|---|---|---|
| A page outside Instagram opens in the app | Only four exact Instagram addresses may open, over https. This is checked when a link is followed, when a request is sent, and when a page opens. A page that still gets past is thrown away. Other links go to your browser. | `Urls`, `PageClient` |
| A page reaches into the app | There is no bridge between pages and the app. The app reads four small facts from the page and checks each one before use. | `MainActivity.readFact`, `StoriesRow` |
| The script that hides posts is misused | It ships inside the app, runs only on `www.instagram.com`, and has its own JavaScript world where the phone supports that. It sends nothing, clicks nothing and never reads cookies or messages. Nothing is downloaded and run later. | `skin.js`, `WebViews.addSkin` |
| Someone listens on the network | https only, no mixed content, only the phone's built-in certificates, and no way to continue past a bad certificate. | `network_security_config.xml`, `PageClient` |
| The sign-in leaks through a backup | Cloud backup and phone-to-phone copying are both off. | `AndroidManifest.xml`, `data_extraction_rules.xml` |
| Another app reads the data | Android keeps it private to this app. Only the launch screen is open to other apps, and it ignores what they send. Files picked for upload must come from another app, never from this one's own storage. | `AndroidManifest.xml`, `PageChrome` |
| Someone glances at recent apps | The preview is blank on Android 13 and later. | `MainActivity.onCreate` |
| A fake update is installed | Android accepts an update only if it has the same signature. The key is kept off GitHub. | [BUILDING.md](BUILDING.md) |
| A build tool is tampered with | One library is used. Every download is checked against a recorded SHA-256, and GitHub steps are pinned to exact versions. | `verification-metadata.xml`, `build.yml` |

The app asks for one permission, internet access.

## If you lose your phone

Open Instagram somewhere else and go to Accounts Center > Password and security > Where you're logged
in, then sign the phone out. **More > Sign out and erase** removes everything from the phone itself, but does not end the sign-in at
Instagram.

## What this does not cover

- A phone that is rooted or has malware with accessibility access.
- Flaws in Android System WebView, the browser engine that draws the pages. Google fixes those through
  the Play Store, so keep it updated.
