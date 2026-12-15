# Security

## Where to get Mikage

The only official place to download Mikage is the [Releases page](../../releases) of this repo. If I publish it somewhere else later (F-Droid, Orion Store, Google Play), I'll list it here and in the README myself.

Copies on other sites weren't uploaded by me and may be old or modified. Mikage installs and signs apps on your phone, so please only get it from a source you trust.

## Checking your copy is official

Every Mikage release is signed with Mikage's release key:

```
CN=Monzurul Hasan, O=Alge.dev, OU=alge.dev, L=Dhaka, ST=Dhaka, C=BD
SHA-256  D6:A2:D6:A8:5B:FA:ED:79:A2:E8:D9:10:F6:02:E7:88:C2:1E:94:88:02:D8:E9:53:B3:39:C2:F9:3C:90:8F:EF
```

Here is how Mikage decides:

- **In the app:** **Settings → About** shows **Official build** with a tick when the running copy is signed with a real key, and **Unofficial build** when it's a plain debug build whose key is public. Mikage reads its own signer to decide, so its in-app updater always checks a download against the key of the copy that's running, whichever key that is.
- **On a computer:** `apksigner verify --print-certs app-release.apk` and compare the `SHA-256 digest` line with the fingerprint above. It's the key every release is signed with, so it stays the same from one update to the next.

Android also won't let a differently signed copy install over an official one, so if an "update" from somewhere else refuses to install, that's why.

## What Mikage connects to

- **GitHub's public API**, once when the app starts, to see if there's a newer release. You can turn this off in Settings → Updates. Nothing about you or your clones is sent.
- **GitHub's release downloads**, only if you turn on **Download and install updates in Mikage** (off by default), to fetch the update APK. See below.
- **Shizuku**, locally on your phone, if you've set it up.
- **Your browser**, when you use **Report an issue**. Mikage only opens a prefilled GitHub issue form there. It sends nothing itself, and you decide whether to submit it.

There are no analytics, ads or trackers.

## In-app updates

The switch is off by default and stays off on a copy signed with a key other than Mikage's. When it's on, Mikage checks all of this before it hands anything to Android's installer:

- It only asks for an address that starts with `https://github.com/mhs003/Mikage/releases/download/`, followed by a tag and a file named exactly `app-release.apk`. Anything else, including any other asset in the release, is ignored. GitHub redirects that address to its own storage, and Mikage follows the redirect without checking where it ends up, so the checks below on the file itself are what you rely on.
- The downloaded APK must be Mikage's own package (`dev.alge.mikage`), and every signer on it must match Mikage's release-key fingerprint. A file with no signer, or with an extra one, fails.
- Its version code must be higher than the one installed, so it can't be used to move you back to an older version.
- Android's own installer then asks you to confirm. Mikage never installs an update silently.

If any check fails, the file is thrown away and nothing installs. Android would also refuse an update signed with a different key anyway.

## The sandbox and device admin

The sandbox needs Mikage to be the owner of a work profile, so Android's setup calls it an admin. That only applies inside the sandbox. It has no control over the rest of your phone, and it can't read your personal apps or data.

The two halves of Mikage talk through one bridge. Only apps signed with the same key as Mikage can use it, so nothing else on your phone can send it commands.

Apps in the sandbox are only as separated as Android's work profile makes them, and clones are only as locked down as the options you pick. Screenshots and anything with accessibility access can still see the screen, and network traffic still goes out through the same connection.

## Spaces and Shizuku

Spaces are made with Shizuku, which runs Mikage's helper as the shell user. That helper only accepts a few fixed commands, and never runs anything you type. Before it changes a space, it checks that the user is a clone profile with a name Mikage gave it, so it can't touch your personal profile, the sandbox, Secure Folder or a clone profile your phone made for its own dual apps. Mikage itself is never put into a space.

Apps in a space are kept apart by Android, the same way any second user is, except that clone profiles share photos and media with your personal side.

Three more helper methods sit in the same service, and they have limits too:

- **`testLaunch`** starts an app's launcher activity in the main user so Mikage can say why it won't start. In the app it's only used for clones, but the service itself accepts any well-formed `package/Activity` name (never Mikage itself), and it waits 3 to 10 seconds, whatever it's asked for. It reads the log without clearing it and sends back only log lines about that app (at most 256 KB, cut at a whole line): its own processes in the main user (so the same app in a space or the sandbox doesn't get mixed in), crash reports that name it, and the system's "Start proc" lines for it. It doesn't return the rest of the log. The log lines are text for you to read, and nothing is run from them.
- **`stopSpace`** stops a space that's running. It runs the same check as the other space commands first, so it only works on clone profiles Mikage made.
- **`runningUsers`** only reads which users are running. It changes nothing.

None of these runs anything you type, and they all need Shizuku, so they only work when you've set it up and authorized Mikage.

## Mikage Lab

Mikage Lab is a separate, experimental app that isn't shipped with Mikage yet; its entry points are switched off in Mikage's build (`LAB_ENABLED`). If it's turned back on, Mikage still never trusts it, binds to it, reads anything back from it or gives it a permission. All Mikage ever does is send Lab one outgoing message with a package name in it, so Lab knows which app you picked, and it sends it only to Lab's own package. Apps inside Lab share one identity, so treat Lab as a convenience, not as isolation.

Lab is signed with its own key and never Mikage's. That matters for two reasons: a compromised or malicious Lab can't pass itself off as Mikage, and it can't push an update over Mikage, because Android only accepts an update signed with the same key as the app it replaces. It also means Lab can't use Mikage's bridge, which only accepts apps signed with Mikage's key.

## Reporting a problem

If you find a security issue, please don't open a public issue. Use GitHub's [private vulnerability reporting](../../security/advisories/new) instead, and I'll get back to you as soon as I can.
