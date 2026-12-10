# Trash Pickup

A native dashboard card for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) that shows **what goes out next, and when**: the next pickup of each waste type as a pill in its color, as trash-card's chips do. Tap it for every pickup of the next two weeks.

- Reads the pickups from any Home Assistant **calendar**, such as the ones Afvalbeheer and Waste Collection Schedule make.
- Recognizes the waste type by words in the pickup's title (`gft`, `papier`, `pbd`, `restafval`...) and shows it with your name, icon and color. A type without words takes everything else, under the pickup's own title.
- Pills sit side by side and wrap onto more lines when the card is narrow, or fill the card one per line.
- Two types on the same day share one pill, their icons side by side like coins: **PBD & General waste**.
- Once today's pickup has been collected (10:00 by default), it makes way for that type's next pickup.

![A mock of the card](docs/mock.png)

*The picture is an HTML mock of the card in a dark skin's colors. On the kiosk Kiosk Satellite draws it in your dashboard's skin, with the Pill card's size, padding and fill.*

## Requirements

- **Kiosk Satellite 2026.12.10 or newer**, with a native dashboard. The card's popup needs 2026.12.10; older releases refuse the plugin.
- A Home Assistant calendar with the pickups as events, all day or timed.

## Installation

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=AivarasAukselis/ks-afval)

Or, in Kiosk Satellite:

1. Open **Settings > Plugin Manager** and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/AivarasAukselis/ks-afval` and choose **Preview**.
3. Review the plugin, choose **Trust and install**, then turn it on.

Then edit a native dashboard, choose **Add card** and pick **Trash pickup** under Information.

Kiosk Satellite installs the latest stable release. A new version in `kiosk-satellite-plugin.json`, pushed to `main` with its section in [CHANGELOG.md](CHANGELOG.md), is published by the **Publish release** workflow; see [Releases](#releases). Every push also builds a ZIP you can download from the run under [Actions](https://github.com/AivarasAukselis/ks-afval/actions) and install with **Plugin Manager > Developer Tools > Install from ZIP**.

## Settings

### Plugin settings (Plugin Manager)

These apply to every Trash pickup card on the kiosk.

| Setting | Default | Meaning |
| --- | --- | --- |
| Pickup calendar | `calendar.afval` | The calendar with the pickups |
| Look ahead (days) | 14 | How far ahead the card and its popup look |
| Hide today's pickup from (hour) | 10 | From this hour today's pickup makes way for the next one. 24 keeps it all day |
| Waste types | See below | Each a **Name**, **Words in the title**, **Icon** and **Color**, matched in order |

The default types:

| Name | Words in the title | Icon | Color |
| --- | --- | --- | --- |
| Organic | `gft` | `mdi:flower` | Lime `#CDDC39` |
| Paper | `papier` | `mdi:newspaper` | Blue `#2196F3` |
| PBD | `pbd` | `mdi:recycle-variant` | Amber `#FFC107` |
| General waste | `restafval` | `mdi:trash-can-outline` | Grey `#9E9E9E` |
| *(the pickup's title)* | *(none: everything else)* | `mdi:dump-truck` | Purple `#926BC7` |

Words are separated by commas, such as `pmd, plastic`, and case does not matter. A type with an empty name shows the pickup's own title. Without a type that has no words, a pickup that no type matches still shows, under its own title with a grey trash can.

### Card settings

| Setting | Default | Meaning |
| --- | --- | --- |
| Show | The next pickup of each type | Or **Every pickup** in the days ahead, the same type more than once |
| At most | All in the days ahead | Or 1 to 4 pills. **1 pill** shows only the next pickup day |
| When | Today, Tomorrow, In 3 days | Or the date (**Fri 11 Dec**, in the kiosk's language), or both |
| Color | Fill the pill | Or **Icon only**: a pill in the card's color with the icon in the type's |
| Show the waste type | On | Off shows only when |
| Position | Centered, side by side | **Left, side by side**, or **Full width, one per line**, with long names cut short |

The card is as tall as its pills: one line, or more when they wrap. A card added before 1.1.0 keeps the one row it had; turn on **Fit to content** under its **Size** to let it grow.

A tap opens the popup with every pickup in the days ahead. The card's **Tap** setting can pick another action.

### From trash-card

The defaults follow this [trash-card](https://github.com/idaho/hassio-trash-card) setup:

| trash-card | Trash Pickup |
| --- | --- |
| `entities: [calendar.afval]` | **Pickup calendar** |
| `next_days: 14` | **Look ahead (days)** |
| `drop_todayevents_from: '10:00:00'` | **Hide today's pickup from (hour)** |
| `pattern`, `label`, `icon`, `color` | **Waste types** |
| `event_grouping: true` | **Show**: The next pickup of each type (`false`: Every pickup). Types on the same day share a pill |
| `day_style: counter` | **When** |
| `card_style: chip`, `color_mode: background` | The pill, **Color** |
| `alignment_style: center` | **Position**: Centered, side by side |
| `items_per_row` | **Position**: Full width, one per line, for 1. trash-card uses it for its card style only, not for chips |
| `with_label: true` | **Show the waste type** |
| `refresh_rate: 60` | Not needed: the day texts change at midnight and the calendar is read again when it changes |

## How it works

The plugin talks only to your Home Assistant, through Kiosk Satellite's connection and token, and sends nothing anywhere else.

1. It reads the pickups with Home Assistant's `calendar.get_events` action, from the start of today to the end of the last day it looks ahead.
2. It reads them again every 30 minutes, a few seconds after the calendar entity changes, and a minute after an error.
3. It matches each pickup to a type, groups them by day and publishes them to the card twice: every pickup, and each type's next one. Each minute it works out Today, Tomorrow and In n days again, and drops today's pickup at the hour you set, without asking Home Assistant.

The plugin's page in Plugin Manager shows the next pickup, or what went wrong. The **refresh** command reads the calendar at once; it can be mapped to a gesture or a dashboard button.

## Troubleshooting

| What you see | Check |
| --- | --- |
| Reading the calendar… stays | The plugin is off, or Kiosk Satellite cannot reach Home Assistant |
| calendar.afval was not found in Home Assistant | Pick your calendar under **Pickup calendar** |
| No pickups | The calendar has no events in the days ahead, or only one today after the hour it hides from |
| Fewer pills than the calendar has | The others are past **Look ahead (days)**, or **At most** is set. With **Show** on the next pickup of each type, a type's later pickups are in the popup |
| Only part of the pills show | The card has a fixed number of rows: turn on **Fit to content** under its **Size** |
| The wrong icon or color | The pickup's title has words of an earlier type. Types are matched in order, so put the more specific one first |

## Development

```sh
python3 tools/test.py          # manifest checks, card templates, JVM tests
python3 tools/card_template.py # writes assets/cards/pill.json and schedule.json from their Python source
python3 tools/build.py         # builds dist/trash-pickup-<version>.zip (needs Android build-tools)
```

| File | Role |
| --- | --- |
| `tools/card_template.py` | Source of the card's templates: the pill and its popup |
| `src/trashpickup/Schedule.java` | Calendar events to pickups: types, days, grouping, texts |
| `src/trashpickup/Hub.java` | Reads the calendar, follows it and publishes the card's data |

`tools/test.py` also checks the templates: that their expressions close and call only functions Kiosk Satellite knows, and that no spacing is left around parts that hide.

## Releases

1. Set the new `version` in `kiosk-satellite-plugin.json`, such as `1.1.0`.
2. Add `## v1.1.0 - date` to `CHANGELOG.md` with what changed. It becomes the release notes Kiosk Satellite shows before an update.
3. Push to `main`. **Publish release** runs the tests, builds the package, tags the commit `v1.1.0` and publishes the release with the manifest, ZIP and checksum. A push that keeps the version publishes nothing.

A release published by hand still works: **Release** (`build.yml`) builds and attaches the package to it.

## Author

Aivaras Aukselis ([@AivarasAukselis](https://github.com/AivarasAukselis)).

## License

Copyright 2026 Aivaras Aukselis. Licensed under the [Apache License 2.0](LICENSE).

The SDK interfaces in `sdk/` and most of the build tooling in `tools/` and `.github/workflows/` come from [Kiosk Satellite Plugins](https://github.com/jxlarrea/kiosk-satellite-plugins) by Xavier Larrea and Kiosk Satellite contributors, also under Apache-2.0. [NOTICE](NOTICE) lists each reused file and which ones were changed. The SDK interfaces are only compiled against and are not part of the plugin package.

This is an independent plugin for [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite), which has its own license. It is not affiliated with Kiosk Satellite, Home Assistant, Afvalbeheer, Waste Collection Schedule or trash-card.
