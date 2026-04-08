# Mock Traffic Plugin Prototype

This repository contains the first implementation slice for the Android Studio mock-traffic plan in [PLAN.md](/Users/imtlll/Documents/mock-plugin/PLAN.md).

## What is included

- An IntelliJ Platform plugin skeleton targeting Android Studio compatible builds.
- A `Mock Traffic` tool window with `Traffic`, `Mock Rules`, and `Devices` tabs.
- An in-process local helper with a control API on `127.0.0.1:17879` and an HTTP proxy listener on `0.0.0.0:17878`.
- In-memory traffic and mock repositories with sample seed data so the UI has something to render immediately.
- `adb`-based emulator discovery plus proxy status display and proxy set/clear actions for Android Emulator.

## What is not included yet

- Automatic Android Emulator discovery.
- Proxy configuration against a real emulator instance.
- Durable traffic persistence and robust proxy hardening.
- Packaging the helper as an external process.

The helper now includes a prototype HTTP proxy and HTTPS CONNECT passthrough path. It is suitable for development experiments, not production use.

## Local development

1. Use JDK 17.
2. Run `./gradlew runIde` to start a sandbox IDE with the plugin loaded.
3. Open the `Mock Traffic` tool window.
4. Use `Start Capture` if the helper has not started automatically.
5. Select a seeded traffic item and click `Mock This API` to create a rule.

## Prototype notes

- The helper currently runs inside the IDE process for development speed. The API boundary is already present, so it can be extracted into a standalone process in a later iteration.
- Traffic data is stored in memory only.
- HTTPS support remains a plan item. The current code is scoped to the HTTP-oriented API and UI contract.
