// swift-tools-version: 5.9
// SpartanKit holds Spartan's rules, words and storage. SpartanUI draws every iOS screen on top of it.
// Both build on macOS too, so the whole app except its thin shell can be checked without Xcode.
import PackageDescription

let package = Package(
    name: "SpartanKit",
    defaultLocalization: "en",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [
        .library(name: "SpartanKit", targets: ["SpartanKit"]),
        .library(name: "SpartanUI", targets: ["SpartanUI"]),
    ],
    targets: [
        .target(name: "SpartanKit"),
        .target(name: "SpartanUI", dependencies: ["SpartanKit"], resources: [.copy("Resources/archivo_variable.ttf"), .copy("Resources/Archivo-OFL.txt")]),
        // Same suite, two runners: `swift test` needs Xcode's XCTest; SpartanChecks runs the
        // identical assertions as a plain executable on Command Line Tools-only machines/CI.
        .testTarget(name: "SpartanKitTests", dependencies: ["SpartanKit"]),
        .executableTarget(name: "SpartanChecks", dependencies: ["SpartanKit"]),
        // Draws the screens to PNG files on a Mac, from the sample day and made-up readings.
        .executableTarget(name: "SpartanPictures", dependencies: ["SpartanUI"]),
    ]
)
