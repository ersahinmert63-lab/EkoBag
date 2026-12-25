// swift-tools-version: 5.10
import PackageDescription

let package = Package(
    name: "EkoBagMac",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .executable(name: "EkoBagMac", targets: ["EkoBagMac"])
    ],
    targets: [
        .target(
            name: "CGVirtualDisplayBridge",
            path: "Sources/CGVirtualDisplayBridge",
            publicHeadersPath: "include",
            linkerSettings: [
                .linkedFramework("CoreGraphics"),
                .linkedFramework("Foundation")
            ]
        ),
        .executableTarget(
            name: "EkoBagMac",
            dependencies: ["CGVirtualDisplayBridge"],
            path: "Sources/EkoBagMac",
            linkerSettings: [
                .linkedFramework("CoreGraphics"),
                .linkedFramework("ScreenCaptureKit"),
                .linkedFramework("VideoToolbox"),
                .linkedFramework("CoreMedia"),
                .linkedFramework("CoreVideo"),
                .linkedFramework("AppKit"),
                .linkedFramework("SwiftUI"),
                .linkedFramework("IOKit")
            ]
        )
    ]
)
