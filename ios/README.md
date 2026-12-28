# Spartan for iOS

- **`SpartanKit/Sources/SpartanKit`**: the rules, words and storage. The Kotlin app is the source of truth,
  and the same inputs must give the same plan, answer and words.
- **`SpartanKit/Sources/SpartanUI`**: every screen, in SwiftUI. What differs between iOS and the Mac is in
  `Platform.swift`.
- **`SpartanApp`**: the app shell, icon and privacy manifest, made into an Xcode project with
  [XcodeGen](https://github.com/yonaskolb/XcodeGen).
- **`docs`**: the App Store [listing](docs/APP_STORE_LISTING.md), [privacy answers](docs/APP_STORE_PRIVACY_LABELS.md)
  and [release checklist](docs/IOS_RELEASE_CHECKLIST.md).

## Checking it without Xcode

From `ios/SpartanKit`, run the tests:

```bash
swift run SpartanChecks
```

Draw every screen from made-up data, then look at the pictures:

```bash
swift run SpartanPictures /tmp/spartan-pictures
```

The tests in `Tests/SpartanKitTests` are the same ones for `swift test`, which needs Xcode. The table in
`ParityTable.swift` was printed by the Kotlin engines with [IosParityDump.kt](SpartanKit/Parity/IosParityDump.kt).

## Building the app

```bash
cd ios/SpartanApp && xcodegen generate && open SpartanApp.xcodeproj
```

**Not done yet:** no Xcode build, Simulator run or iPhone run has been made of this version. The
[checklist](docs/IOS_RELEASE_CHECKLIST.md) lists what only those can show, and the
[listing](docs/APP_STORE_LISTING.md) names what Android has that iOS does not.
