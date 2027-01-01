# DayOne 2.4

Installs over 2.3 and keeps every project, photo, note, streak and setting. You'll be asked
to accept the privacy policy again, once, because this version can use the internet for
the first time - see the next section.

## DayOne updates itself

- **New versions are found and downloaded for you.** When you open the app it looks at this
  releases page, at most twice a day, and downloads a newer version over Wi-Fi. On mobile
  data it asks first.
- **Installing** needs one switch the first time, Android's "allow from this source". After
  that, on Android 12 and later, updates go in by themselves overnight while the screen is
  off. Older versions of Android ask you each time.
- **Settings -> About -> Updates** has a button to check now, and a switch to turn all of it
  off. With it off, the app contacts GitHub only when you press the button.
- **Your photos still never leave the phone.** The app refuses secure connections to
  anything but GitHub, and sends nothing but the request itself. The build for Google Play
  has no updater and, as before, no internet permission.

## Compare two days

**Compare two days**, on a project's page, puts any two photos on top of each other with a
line to drag between them. Pick either side from the strip, swap them, or share the pair
side by side.

## Reminders

- Snoozing was forgotten if Android restarted the app in the meantime, and a repeat could
  arrive before the snooze was up.
- Just opening the app ended the day's repeats and cleared the notification.
- The home screen says so when notifications are switched off, since reminders can't work.

## Taking the photo

- New projects save exactly the square outlined on screen. Existing projects keep framing
  the way they always have; **Save exactly what's in the frame** in the project's settings
  switches them over.
- Photos taken after turning the phone came out rotated.
- Pressing back while reviewing a shot returns to the camera instead of losing it.
- A shot that fails to save now says so. A double tap on the shutter takes one photo.
- A photo taken before midnight and saved after it goes to the day it was taken.
- Opening the camera from a notification and pressing back left a blank screen.

## Backup, restore and import

- Backups now carry everything: settings, skipped days, start dates, second reminders,
  archived projects and framing. Backups from older versions still restore.
- One unreadable photo no longer stops the whole backup; it is reported instead.
- Leaving the screen no longer cancels a backup, restore, import or delete.
- Two projects with the same name are no longer merged on restore.
- Retaking a photo replaces its gallery copy rather than adding another, and copies are
  filed under the day they belong to.

## Videos

- Imported photos that were stored sideways are upright.
- "Day N" is right when a video runs newest first or shows only favourites.
- Ages are right to the day in every time zone.
- Your overlay choices are remembered.

## Calendar, streaks and looks

- Days before a project started no longer count as missed. Skipping a day can be undone,
  and a past missed day can be marked as skipped from the calendar.
- In the light theme, accent-coloured text was too pale to read comfortably. It is now a
  darker shade of the accent you chose, and chips and buttons follow your accent too.

---

# DayOne 2.3

## The overlay stays where you put it

A stray drag while **Move overlay** was on could shift the reference photo out of
alignment, and the only way back was guessing. Three fixes:

- **Lock the overlay in place** - in the overlay sheet on the capture screen and in
  Settings -> Overlay & guides. While it's locked, no drag or pinch moves or resizes the
  overlay, the size slider is disabled, and the move button becomes a padlock that only
  unlocks. The capture screen's pinch still zooms the camera as before.
- **Locking remembers the position**, so there is always one to go back to.
  **Save position** / **Restore saved** sit next to it for the times you want to try
  something and come back.
- **Undo** appears while you're adjusting, next to **Lock here**, and puts the overlay
  back exactly where it was when you started adjusting.

The overlay's offset and size are now printed as numbers ("+4%, -7%, 112% size"), so a
position you like can be written down and dialled back in by hand.

Nothing about this changes stored data: the new preferences are additive with defaults,
and Room's identity hash is unchanged, so 2.3 installs over 2.2 keeping every project,
photo, note and streak.

---

# DayOne 2.2

## Photos that were only inside the app

"Save a copy to your gallery" only ever applied at the moment a photo was taken, so
anything imported - or shot before the setting was switched on - stayed invisible to the
Gallery and Files apps. Two fixes:

- **Copy existing photos to your gallery**, in Settings -> Photos & storage, walks every
  project and copies what is missing into `Pictures/DayOne/<project>`. Photos already
  there are skipped, so running it twice costs time but never duplicates anything. There
  is a per-project version in each project's settings.
- **Importing now honours the setting.** If a copy to the gallery is switched on, photos
  you import land in the gallery folder the same way a photo you just took does.

Gallery copies are named after the file on disk, so a photo is recognised as already
copied no matter which route put it there.

## Settings, reorganised

Settings was one long scroll mixing appearance, camera, reminders, video and backup.
It is now an index of eight sections - Appearance, Camera, Overlay & guides, Reminders,
Video, Photos & storage, Backup & restore, About - each on its own screen. Every row on
the index shows its current state ("Dark - custom accent", "1080p - 30fps - 150ms per
photo"), so most questions are answered without opening anything.

The wording went with it. Labels say what happens rather than naming the mechanism:
"Check the shot before it's saved" instead of "Review before saving", "Ask again every"
instead of "Repeat every", "Keep the screen awake" instead of "Keep the screen on". A new
**Where things are kept** panel lists all four locations - app folder, gallery folder,
exported videos, backups - in one place.

## The icon is a circle again

Back to the original ring mark, across the launcher icon, the themed monochrome icon, the
launcher shortcuts and the status-bar notification glyph. The camera-body icon lost its
detail at small sizes; a ring does not.

---

# DayOne 2.1

Fixes the shutter, makes the overlay and video pace adjustable, adds a screen-based face
light, and puts the app in shape for a Play Store listing.

## Fixed

- **The shutter button did nothing.** `CameraController.bind(...)` was called with a
  trailing lambda, which bound to its `onError` parameter instead of `onReady`, so
  `cameraReady` never flipped to true and the button stayed disabled for ever. The call
  now names its arguments, and the button is an ordinary `clickable` with a proper
  "Take photo" content description.

## Updating keeps everything

The database schema is byte-identical to 2.0 (same Room identity hash), every new setting
is a preference with a default, and photo paths, package name and signing key are
unchanged. Updating over 2.0 keeps all projects, photos, notes, streaks and settings. A
1.x install still gets the non-destructive 1 → 2 migration.

## Video pace

- Time per photo now has quick presets (50ms / 80 / 100 / 150 / 200 / 330 / 500 / 1s) plus
  a fine-tune slider from 30ms to 1s in 10ms steps, labelled in photos-per-second.
- The Mbps quality picker is gone. Bitrate is derived from the resolution and frame rate,
  which is the only thing that was really being chosen.

## Capture

- **Face light** — the area around the crop frame becomes a soft white panel and the
  screen goes to full brightness, lighting your face in a dim room. Toggle in the top bar,
  brightness adjustable.
- **Guide oval size** is now adjustable on its own, separately from the crop tightness.
- **Overlay size** has a slider as well as the existing pinch gesture.

## Ready to publish

- First-run onboarding: what the app does, terms and privacy acceptance, then camera and
  notification permission priming with reasons. Re-runs if the terms change.
- Terms of use, privacy policy and open-source licences are readable inside the app -
  it has no internet permission, so a hosted page would be unreachable - and mirrored in
  `PRIVACY.md` and `TERMS.md` for the Play listing.
- `USE_EXACT_ALARM` dropped from the manifest: Play restricts it to alarm-clock apps and
  declaring it is grounds for rejection. Reminders use the user-granted
  `SCHEDULE_EXACT_ALARM` and fall back to inexact alarms.
- Releases now also build an `.aab` App Bundle for Play alongside the sideload `.apk`.
- `docs/play-store.md` carries the listing copy, the data-safety answers ("no data
  collected", "no data shared"), permission justifications and a pre-launch checklist.
- Birthday picker starts 18 years ago instead of today.
- Long-press the launcher icon for shortcuts straight into the projects that still need a
  photo today.

---

# DayOne 2.0

A big pass over every part of the app: settings you can actually change, an overlay that
makes lining up the shot easy, a video export that works, and schedules that fit real life.

## Reminders on the days you choose

- **Pick your days.** Every project has its own set of weekdays - every day, Mon-Fri,
  weekends, or anything like Mon/Wed/Sat. Days that aren't scheduled never send a
  reminder.
- **Streaks understand rest days.** A day outside the schedule doesn't count towards the
  streak *and doesn't break it*, so a Mon/Wed/Sat project can run a 200-day streak
  without shooting on Tuesdays.
- **Change the reminder time whenever you like** from the project's settings screen, with
  a proper clock picker instead of plus/minus buttons.
- **A second reminder** later in the day, if mornings don't always work.
- **Repeat interval and cut-off time are yours to set** - repeat every 15 minutes to 3
  hours, and stop at whatever time you choose instead of pestering you until midnight.
- **Notification buttons**: take the photo, snooze an hour, or skip today. A skipped day
  is deliberate, so it keeps the streak intact.
- Reminders re-arm themselves after a reboot, a clock change, a timezone change, and
  after the app updates.

## A far better capture overlay

- **The crop frame is drawn on screen.** The square that actually gets saved is outlined,
  and everything outside it is dimmed, so what you line up is what you get.
- **Five overlay styles**: ghost, outline (edge-detected - by far the easiest to line up
  against), split screen, stripes, or off.
- **Choose the reference photo**: yesterday's, the very first one, or any day you pin from
  the timeline.
- **Move and resize the overlay** with a drag and a pinch, and mirror it if it came from
  the other camera. Your adjustment is remembered.
- Opacity slider on the main screen, plus grids (thirds / fine / centre cross), a head
  guide oval that matches the auto-crop, tap-to-focus, pinch zoom, torch, and a
  self-timer (3/5/10s).
- **Review before saving** - check the shot and retake it before it counts for the day.
  A retake you discard no longer overwrites the photo already saved.

## Video export that actually produces a file

- The exporter was rewritten. It previously drew frames with `Surface.lockCanvas()` on a
  MediaCodec input surface, which is not allowed and cannot produce a valid video; it now
  renders through OpenGL ES on the encoder's surface with proper frame timestamps.
- **Saved where you can get to it**: the finished MP4 is copied to `Movies/DayOne`, so it
  appears in your gallery and Files app, and survives uninstalling the app. Play and
  Share buttons are right there.
- Choose resolution (720/1080/1440), frame rate, time per photo, and quality; optional
  crossfade between days, reverse order, and favourites-only.
- Overlays: day number, date, age, year, per-day notes, project name, and a progress bar.
- Runs in the background with progress and a cancel button - leaving the screen no longer
  kills the export.

## Settings, rebuilt

- A real settings screen: theme (system/light/dark), pure-black dark mode, Material You
  colours, accent colour, capture behaviour, overlay defaults, reminder defaults for new
  projects, and video defaults.
- A per-project settings screen: name, colour, birthday, reminder time and days, repeat
  behaviour, auto-crop and crop tightness, storage used, delete.
- Shortcuts to the system notification and battery-optimisation screens, since those are
  what actually keep reminders on time.

## Not losing your photos

- **Backup to a .zip** in `Documents/DayOne` - every project, photo, note and setting.
  It lives outside the app, so it survives uninstalling.
- **Restore** merges a backup back in: existing days are kept, missing ones filled.
- **Import photos** into a project from your gallery; each photo's date comes from its
  filename or EXIF data, so old photos land on the right days.
- Optional **copy every photo to `Pictures/DayOne`** as you take it.
- The database migration from 1.x is a real migration, so updating keeps every project,
  photo and streak.

## Everywhere else

- Project list shows each project's latest photo, streak, and today's status, with a
  one-tap capture button and a daily progress summary.
- Project home has streak/best/total/completion stats and a month calendar showing shot,
  missed and rest days.
- Timeline is a swipeable pager with notes per day, favourites, share, pin-as-reference
  and delete.
- Archive projects you've paused instead of deleting them.
- Rebuilt on Kotlin 2.0, AGP 8.7, compileSdk 35, Material 3 with dynamic colour.
- Unit tests cover the streak and schedule rules.

Still completely offline: no `INTERNET` permission, no accounts, no tracking.

## One more thing

The app promised to be network-incapable, but 1.x quietly shipped with
`android.permission.INTERNET` merged in from a dependency's manifest (Coil declares it
for remote image loading; DayOne only ever loads files from disk). 2.0 removes it from
the merged manifest, so the app now genuinely cannot reach the network at the OS level,
whatever any library tries.
