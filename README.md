# Freesheet

A free news app for Android and iPhone that gathers headlines from many outlets in one place. There is no account, no server and no paywall: the phone reads each outlet's public feed directly, and your choices stay on the phone.

Stories that need payment are left out, never unlocked. Most stories open on the publisher's own site.

## What it does

- **Today**: one front page, with tabs for UK, World, India, Tech, Sport, Business, Stocks, Money, Crypto, Metals, Science and How-to.
- **Compare coverage**: reports of the same event from different outlets become one card.
- **Topics**: follow topics to move them up, or hide words you don't want to see.
- **Sources**: 31 outlets and 51 feeds, each outlet with its own switch. You can report a story that asked you to pay.
- **Saved**: bookmarked stories, and a morning edition of up to twelve stories, collected after 07:00 on Wi-Fi.
- **Widget**: the top three stories on the home screen.
- Dark mode, large text and screen reader labels.

## Building it

### Android

You need Android 16 (API 36) or newer on the phone. To build, you need a JDK, Gradle and the Android SDK with platform 37.

On Windows, `build.ps1` expects them in `%USERPROFILE%\android-tools`, in folders named `jdk`, `gradle` and `sdk`:

```powershell
.\build.ps1 testDebugUnitTest assembleRelease
```

The finished apps are copied to `out`. Add `-Live` to make the tests read the real feeds too.

With your own Gradle, run `gradle testDebugUnitTest assembleRelease`. Android builds can fail on long Windows paths, so keep the folder path short.

The release build is signed with the local debug key, so it is meant for your own phone, not for a store.

### iPhone

The iPhone app is in `ios`. It is written in Swift and SwiftUI, uses no outside packages, and needs iOS 26 or newer. To build it, you need a Mac with Xcode 26 or newer.

Open `ios/Freesheet.xcodeproj`, choose an iPhone simulator and press Run. From a terminal, the tests run with:

```sh
cd ios
xcodebuild test -project Freesheet.xcodeproj -scheme Freesheet -destination 'platform=iOS Simulator,name=iPhone 17'
```

Put `TEST_RUNNER_FREESHEET_LIVE=1` in front of `xcodebuild` to make the tests read the real feeds too.

To run it on your own iPhone, choose your team under Signing & Capabilities for both the Freesheet and FreesheetWidget targets. If Xcode says the bundle identifier or the App Group is taken, change them to your own. The App Group is named in `ios/Config/Freesheet.entitlements` and `ios/Shared/TopStories.swift`.

## About the news

This repository holds only the app's code. The stories belong to their publishers. Several outlets allow their feeds to be used for personal, non-commercial reading only, so check their terms before you share a built app or use it for anything else.

Freesheet is not connected to or endorsed by any of the outlets it reads.

## Licence

The code is under the [MIT licence](LICENSE). It does not cover the news stories, pictures or names of the outlets.
