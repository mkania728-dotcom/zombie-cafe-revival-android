# Zombie Cafe fixes and friend play

Changes on top of the public JP v0.1 APK (English-translated Japanese 1.7.0,
SHA-256 `8a9a77163bc571b77899e254103ccb373155ec29fe76899e7d1bf254b78a1e07`). The APK itself is not included.
This is separate from `jp/english/build.py`, which builds v0.1.

## What changes
- Fixes the freeze when a sound effect is released
- Tapping a Toxin pack says purchases are not available instead of crashing
- Removes the Facebook invite entries that crash
- Cafe rating rises half as fast (0.25% per customer served instead of 0.5%)
- Friends button: friend codes, friends list, encrypted cafe sharing over free public MQTT relays
- The random cafe on the map loads the chosen friend's cafe, with raiding enabled (closed cafes too)

## Build
    APKTOOL=/path/apktool.jar python3 build.py original.apk debug.keystore alias_name PASSWORD ZombieCafe-friends.apk

## Files
- `java/` friend menu and relay client
- `native/friend.c` source of the code placed in the game library (the compiled bytes are in the patch list)
- `native/lib-patches.txt` every byte changed in the game library
- `smali.patch` Java-side changes to the game

## Status
Loading and raiding a café copy worked in a BlueStacks play-test. Visiting through the online relay
is still being tested, and a two-player visit has not been tried. The 5% money transfer and other raid features are not built yet.
Anyone who has your friend code can read or overwrite your shared cafe, and public relays may drop it.

## Patcher release
`patcher/Patch.java` applies these changes to the v0.1 APK on a PC with only Java (it runs the bundled
apktool and apksig). `patcher/make_data.py` makes its `lib.delta` and `classes2.dex`.

## Backup and restore
Friends menu: **Back up my game** writes the save to one zip through the system file picker; **Restore a backup**
loads it on another device and applies it at the next start. Not yet tried on a device.

