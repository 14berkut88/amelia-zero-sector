# AMELIA: ZERO SECTOR — prototype 0.2.0

Android top-down real-time strategy prototype. Original Kotlin + Android Canvas, no external assets or third-party game engine.

## Current prototype
- Landscape, top-down industrial sector map with Soviet-retrofuturist visual language.
- Tap a friendly unit to select it; drag a rectangle to select several units.
- Tap the battlefield to issue an order. The bottom command button cycles between movement, attack-move and hold-position modes.
- Units automatically acquire enemies, fire, and capture control points.
- Buildings provide cover and block line of sight; units use simple local steering to get around obstacles.
- Five recruitable unit classes, enemy AI recruitment, supply economy, three capture points, base health and mission progression.

## Controls
- Tap friendly soldier/vehicle: select.
- Drag on empty battlefield: box-select friendly units.
- Tap ground after selection: issue current command.
- Tap an enemy after selection: focus selected units on that target.
- Bottom five buttons: recruit unit type.
- `ПРИКАЗ / АТАКА / ДЕРЖАТЬ`: cycle order mode.
- `ОБОРОНА / СБРОС`: order the player force to defend the home base or resume advancing.
- Two-finger drag: move camera. A one-finger drag from the far-right edge also pans the camera.

## Build APK with GitHub Actions
Push the project to a GitHub repository on branch `main` or `master`, then open Actions → Build APK. Download the `AMELIA-ZERO-SECTOR-debug-apk` artifact and extract the APK.

The workflow uses Java 17 and Gradle 8.7. No Godot, Android Studio, or local PC is required.

## Main source
`app/src/main/java/com/warsquads/game/GameView.kt` contains the game loop, unit simulation, RTS input, drawing, capture logic and AI.

## Known prototype limitations
This is the first top-down conversion, not a finished RTS. Obstacle avoidance is lightweight local steering rather than full pathfinding; squads are currently selected as individual units; cover is a simple damage reduction; save/load, campaign map, fog of war, formation editor and advanced tactical AI are not implemented yet.
