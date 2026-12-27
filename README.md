# Following

A small Android app that shows Instagram the way it used to be: posts from the accounts you follow,
newest first, with your stories on top. Messages, search, your profile and everything else are one
tap away. It is installed directly, not through Google Play.

It is a personal project and is not connected to Instagram or Meta.

## What it does

- **Home** opens Instagram's own Following feed, which is newest first. Ads and any suggested posts
  that slip in are hidden. If Instagram jumps back to its mixed feed, the app returns to Following.
- **Stories** sit above the feed. Tap one to watch it full screen. Scrolling down covers the row, and
  the top of the feed brings it back.
- **Search** finds people. The grid of suggested posts under the search box is hidden.
- **Messages** and **Profile** have their own buttons. **More** has notifications, saved posts, the
  Favorites feed, settings and the switches below.

## When something looks wrong

Instagram changes its site without notice, so parts of this will need fixing from time to time. The
app is built to show *more* rather than less when that happens. Under **More** you can:

- turn off **Following-only view** to see Instagram's site exactly as it is;
- turn on **Instagram's own bottom bar** to reach anything the app has no button for;
- open the **Layout report**, which counts what the app found on the page. It has no names, messages
  or addresses, and it leaves your phone only if you copy it.

## Limits

- No notifications. Keep the official app installed if you want alerts.
- Sign in with your Instagram username and password. "Log in with Facebook" does not work inside apps
  like this one.
- No camera or microphone, so no voice notes or calls. Photos and videos can be picked from the phone.
- Instagram's terms do not allow modified versions of its products, and Meta decides what counts.
  This app sends nothing that Instagram's own pages would not send, but no unofficial app is free of
  that risk.

## More

- [How the app protects your account](docs/SECURITY.md)
- [Building, signing and releasing](docs/BUILDING.md)
