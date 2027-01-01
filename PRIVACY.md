<!-- Mirror of the policy shown in-app (Settings -> Privacy policy). Keep both in step. -->

# Privacy Policy

Last updated: January 2027

Short version: DayOne collects nothing and sends nothing about you. Your photos,
notes and settings stay on your device. The only thing the app uses the internet for
is fetching its own updates from GitHub, which you can turn off. There is no account
to create and no data to delete from a server, because there is no server.

What the app stores, and where
- Photos you take are written to this app's private folder on your device.
- Dates, notes, favourites, streaks, project names and settings are stored in a
  local database and preferences file on this device.
- Videos you export, photos you choose to copy to your gallery, and backup files
  you create are written to the folders you would expect (Movies, Pictures,
  Documents) on this device.

Updates, the only use of the internet
When you open the app, at most twice a day, it asks GitHub for the latest version of
DayOne, and downloads it if it is newer. Like any web request, this lets GitHub see
your IP address. Nothing else goes with it: no photos, no notes, no identifier, and
nothing about your phone or how you use the app. GitHub's own privacy statement covers
what it does with such requests. Turn off "Update automatically" in Settings, About,
and the app contacts GitHub only when you tap "Check for updates".

The copy of DayOne from Google Play is updated by Google Play instead. It does not
request the INTERNET permission, so it cannot open any network connection at all.

What the app sends besides that: nothing
The app is set up to refuse secure connections to any address other than GitHub's, and
all unencrypted ones, whatever a bundled library tries to do. There is no analytics, no
crash reporting, no advertising and no tracking of any kind.

Face detection
To keep your face in the same place from day to day, photos are analysed on-device
by Google's ML Kit face detection using a model bundled inside the app. The image
never leaves the device and no face data is stored beyond the coordinates of the
crop, which stay in the local database.

Permissions and why they are needed
- Camera: to take your daily photo. Used only while the capture screen is open.
- Notifications: to remind you to take the day's photo.
- Alarms and reminders: to schedule those reminders at the time you choose.
- Run at startup: to restore your reminders after the phone reboots.
- Internet and network state: to look for and download updates, and to wait for Wi-Fi
  before doing so. Not in the Google Play copy.
- Install apps: to install those updates, once you have allowed it. Not in the Google
  Play copy.
- Storage (Android 9 and older only): to save exported videos and gallery copies
  to shared folders. Newer versions of Android need no storage permission for this.

Sharing
Nothing is shared automatically. When you tap Share, Android's own share sheet
hands the file to whichever app you pick; that app's own privacy policy then
applies.

Children
DayOne is not directed at children under 13 and collects no personal data from
anyone.

Deleting your data
Deleting a project removes its photos from the device. Uninstalling the app removes
the database, settings and all photos in the app's folder. Files you exported to
your gallery, Movies or Documents stay until you delete them yourself.

Contact
Questions about this policy can be raised on the project's GitHub repository.
