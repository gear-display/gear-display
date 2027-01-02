# Gear Display

A free Android app that shows your current virtual gear in very large numbers on a phone on your handlebars.

**Works with the ThinkRider X2Max and VS200 shifter**, with the shifter paired directly to the trainer.

**Your training app must connect to the trainer by ANT+, not Bluetooth.** See [What you need](#what-you-need).

Not connected with or endorsed by ThinkRider. Use it at your own risk.

<p>
  <img src="screenshots/gear.png" width="24%" alt="Gear 16 in very large white numbers">
  <img src="screenshots/near-the-end.png" width="24%" alt="Gear 22 in yellow, close to the hardest gear">
  <img src="screenshots/lowest-gear.png" width="24%" alt="Gear 1 in red, marked lowest">
  <img src="screenshots/settings.png" width="24%" alt="Settings, with the 5%, 8% and 12% modes, sounds and vibration">
</p>

**[Watch a 45-second video of it working](https://youtu.be/W-FAE81RRkw)**

## What it does

- **Big gear number**, numbered from 1, the easiest. You can switch to the trainer's own numbers, such as -15 to +10.
- **Colours near each end:** yellow, then orange, then red on the last gear.
- **Sounds and vibration:** different sounds for easier and harder gears, and a ding on the first and last gear. Each
  can be turned off.
- **5%, 8% and 12% modes:** see which mode the trainer is in and change it from the app.
- **Normal mode:** the X2Max it was tested on goes back to 8% when it is switched off. Choose your normal mode and the
  app offers to switch back to it.
- **Connects by itself** after the first time, and keeps the screen on while it is open.

It has no adverts, no tracking and no internet permission. Your shifter stays paired to the trainer, so shifting works
exactly as before.

## What you need

- An X2Max with a VS200 paired to it. That is the only trainer it has been tested on. Others that work with the VS200
  may work too. If you try one, please say how it went in [Issues](../../issues).
- A phone with Android 8 or later. There is no iPhone version.
- A training app connected to the trainer by **ANT+**, which on most computers means plugging in a USB ANT+ dongle.

Gear Display needs the trainer's Bluetooth connection for itself. This is what happened with ROUVY on a laptop and an X2Max:

| ROUVY connected by | Gear Display connected by | Result |
|---|---|---|
| ANT+ | Bluetooth | Works |
| Bluetooth | Bluetooth | Gear Display cannot connect |

Other training apps have not been tested, but expect the same. If yours can only use Bluetooth, Gear Display will not work
alongside it.

## Install

1. On your phone, download the `.apk` file from [Releases](../../releases).
2. Open it. Android will ask you to allow installs from your browser or file app. Allow it, then tap **Install**.
3. Open **Gear Display** and tap **Try the demo** to see how it looks.

Install a newer version straight over the old one to keep your settings.

## First ride

1. Start your training app and connect it to the trainer by ANT+, not Bluetooth.
2. If another trainer app is open on any phone, close it.
3. Open Gear Display, tap **Connect trainer**, allow Bluetooth and choose the trainer. On Android 11 or earlier, Android
   asks for location permission instead, because it treats a Bluetooth search as location use.
4. Shift to both ends once. The ding should come exactly when the shifter runs out of gears. If not, correct the lowest
   or highest gear in **Settings**. These use the trainer's own numbers, such as -15 and 10.

**Stop pedalling before you change between 5%, 8% and 12%**, because the resistance may jump. The app always asks first.

## Questions and problems

Please use [Issues](../../issues), and include your trainer model, phone and Android version. This is a spare-time project,
shared as it is, so replies and fixes are not guaranteed.

## Support the app

Gear Display is free. If it is useful to you, you can [buy me a coffee](https://buymeacoffee.com/geardisplay).

If the coffees cover the $25 fee for a Google Play developer account, I will use them to try to get the app onto the Play
Store, which would make it easier to install. Thank you!

## How it works

The trainer has a Bluetooth service, `FD00`. The app listens on `FD09` and writes to `FD0A`. The last byte of each message
is the low byte of the sum of the others.

| Message | Meaning |
|---|---|
| `A5 04 17 C0` | Sent: ask for the current gear |
| `D9 06 17 SS GG CS` | Received: step size SS in percent, gear GG as a signed byte. Also sent on every shift |
| `A5 05 16 NN CS` | Sent: set the step size to 5, 8 or 12 percent, only after you confirm it |

The app sends nothing else. Thanks to these projects, whose published notes and tests made this possible:
[thinkrider-gear](https://github.com/SoNdA11/thinkrider-gear), [argus-cyclist](https://github.com/SoNdA11/argus-cyclist)
and [BikeControl](https://github.com/OpenBikeControl/bikecontrol).

## Build it yourself

On Windows, with Python, a Java 17 JDK, Android build-tools 35 and the Android 35 platform:

```powershell
$env:GEAR_KEY_PASSWORD = "choose-a-password"
python android\build.py <jdk folder> <build-tools folder> <android.jar>
```

An app you build yourself has a different signature, so uninstall the released one first.

## Licence

[MIT](LICENSE)

---

Also by the maker of [StellarFITS](https://stellarfits.co.uk).
