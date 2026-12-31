<div align="center">

# TAZ

**A private, offline vault for your notes, passwords and files.**

No account. No cloud. No tracking. Everything stays on your phone.

[![Latest release](https://img.shields.io/github/v/release/zero7goat/TAZ?style=for-the-badge&label=download&color=2ea44f)](https://github.com/zero7goat/TAZ/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](#built-with)
[![License](https://img.shields.io/github/license/zero7goat/TAZ?style=for-the-badge)](LICENSE)

### [⬇️ Download the latest APK](https://github.com/zero7goat/TAZ/releases/latest)

</div>

---

## Download & install

1. Open the **[Releases page](https://github.com/zero7goat/TAZ/releases/latest)**.
2. Under **Assets**, download **`TAZ-<version>.apk`**.
3. Open the file on your Android phone. If asked, allow *"Install unknown apps"* for your browser or file manager.
4. Launch **TAZ**, set a passcode, and you're done.

> TAZ is not on the Play Store. You can verify the download with the SHA-256 checksum published in each release.

## Screenshots

<div align="center">

<img src="screenshots/notes.png" width="18%" alt="Notes">
<img src="screenshots/note.png" width="18%" alt="An open note">
<img src="screenshots/passwords.png" width="18%" alt="Passwords">
<img src="screenshots/files.png" width="18%" alt="Files">
<img src="screenshots/settings.png" width="18%" alt="Settings">

</div>

<sub>Everything in the screenshots is made up.</sub>

## Updating

**Make a backup first** (Settings → Backup and transfer → Back up to a file). Then open **Settings → About TAZ → Check for updates**, or install the new APK over the old app. **Do not uninstall TAZ**: that deletes your data.

Coming from 1.0? It is a separate app. Make a backup there and restore it in the new TAZ.

## New in 3.2
A bug-fix update. **Make a backup first, then install it over the old app. Do not uninstall TAZ: that deletes your data.**
- **Backups**: saving over an older, bigger backup could make a file that did not open. That is fixed, and such files made earlier open again. A failed backup no longer destroys the older one. Damaged files are named, and you can back up without them. A failed automatic backup now tells you why
- **Notes**: nothing you type while TAZ is saving gets lost, a note that could not be saved is kept and tried again, and very long notes no longer close the app
- **Recordings**: a recording that could not be stored is kept and stored later, and recording stops before the phone is full
- **Locks**: removing a lock, sharing or editing a locked file and exporting locked notes to a spreadsheet ask for the passcode. Changing the phone's clock no longer shortens the wait after wrong passcodes. After a fingerprint or face is added to the phone, the passcode is needed once
- **Also fixed**: reading a QR code from a picture, clearing copied passwords after Android closed TAZ, and clearer texts about what a restore replaces

## New in 3.1
- **Passkeys in backups**: encrypted backups and *Move to a new phone* now include your passkeys. Restoring never removes passkeys that are already on the phone. Backups made with earlier versions don't hold any, so make a new one
- **Unsaved work survives the lock**: drawing on a photo, cropping, covering parts, signing or rearranging a PDF, joining PDFs and scanning pages open again where you were after TAZ locks or the phone is turned. It is kept in memory only, so closing TAZ completely still drops it
- **Tablets and landscape**: tabs down the side, the list on the left and the open note, login or file on the right, with its row marked. Every tab keeps what you had open. On a phone held sideways, files use the whole screen
- **Backup reminder**: a dot on the Settings tab and a card inside when there is no recent backup, or an old one misses changes. *Not now* hides it for two weeks
- **Fixed**: with a note open on a wide screen, tapping a login or Search showed nothing; turning the phone dropped unsaved typing in a login and stopped a running move to a new phone; one unreadable note could block every manual backup; opening a tool on a file sometimes said the file was damaged when it wasn't; a camera cut-out could cover part of a page in landscape

## New in 3.0
- **Names are encrypted too**: login names and websites, file and folder names, keywords, descriptions and tags. Existing ones are converted by themselves after the update
- **Stronger passcode protection**: three times as much work for anyone trying to guess it. Your passcode stays the same and is upgraded the next time you type it
- **Gradient colours**: Ocean, Aurora, Sunset, Berry, Ember and Midnight, next to the plain ones, with a live preview
- **New fonts**: Figtree, Nunito and Lora join Poppins. Liberation Serif and DejaVu Sans Mono are gone
- **A clearer Sort and view**: view, order and filters in one short panel, the same on Notes, Files and Passwords
- **Tidier Settings**, sorted into groups, with a new **About TAZ** page for updates, what's new, privacy and licences
- **Safer autofill and passkeys**: TAZ only believes real browsers about which site is open. It asks before a login is filled in an app for the first time, on a different site or on an unencrypted page. Passkey account names stay hidden while TAZ is locked
- Unencrypted temporary files left behind by an interrupted recording or share are cleaned up at the next start

> A note shown in the home-screen widget is still readable there. Dates, sizes, types and the apps a login was used in are not encrypted.

## New in 2.9
- **Notes are encrypted**: titles, text, descriptions, earlier versions, templates, pictures and sketches, with a key protected by the Android Keystore. Notes from earlier versions are converted by themselves after the update
- **Move to a new phone over Wi-Fi**: scan a code on the old phone and everything copies straight across, encrypted, with no cloud and no internet. The new phone checks it all before anything is replaced
- **Better scanning**: TAZ finds the edges of a page, straightens it and evens out the light. Choose black & white, grey or colour, correct the corners by hand, and reorder or delete pages before saving
- **Undo everywhere**: after renaming, moving or deleting a note, login, file or folder. A deleted folder comes back with what was in it
- **No drawing over TAZ**: other apps' floating windows are hidden while TAZ is open (Android 12 and later); on older versions, taps through them on TAZ's pages are refused
- **Private keyboard**: the keyboard is asked not to learn from what you type in TAZ. Most keyboards do as asked

## New in 2.8
- **Files open as files**: a tap shows the photo, PDF, text, sound or video itself, full screen. Share, draw, crop, sign and pages are along the bottom, and tags, dates, description and the text inside are in Details
- **Rename with a long press**: files, notes, logins and folders. A file keeps its ending when you leave it out
- **Notes formatted as you write**: tappable checkboxes, headings, bold, highlights, quotes and links instead of raw marks. Enter goes on with a list, Enter on an empty item ends it
- **Voice notes**: pause and go on, see the sound, listen and name it before saving, record from + inside a note and play it there. A recording cut off by the lock is saved in Files
- **Sound and video**: a new player page with ten seconds back and forward
- **Autofill**: make and save a strong password when you sign up or change one, sign-ins split over two screens, codes with one box per digit, and logins for one site on a shared host are no longer offered on another
- **Fixed**: swiping between photos no longer shows a photo that has its own lock

## New in 2.7
- **A new look**: every page is redrawn with simple cards, folders as tiles, search and sorting behind two icons, and one + button. Blue is the standard colour; pick another in Settings
- **Faster**: pages, lists and typing in long notes do less work, and TAZ is prepared for speed when it is installed
- **Notes**: headings with foldable sections, tables, code blocks, find and replace, word count, text size, a daily **journal**, voice notes, merge and split, and sharing as PDF or picture
- **Sketches**: straight lines, arrows, typed text, and moving or resizing what you drew
- **Search inside files**: PDFs, text files and English text in photos, read only on your phone (can be turned off)
- **File tools**: join, reorder and sign PDFs, crop pictures or black parts out, open and make ZIP files, save smaller copies, expiry dates, and a player that remembers where you stopped
- **Passwords**: recovery codes you tick off, a QR code to join your Wi-Fi, payment cards shown as a card, large-text passwords and easy-to-say passwords
- **Home screen**: a widget with one note and a tickable checklist, Search when you long-press the icon, a New note tile, and *Save to TAZ* in other apps' share menu (off while TAZ is disguised)
- **Security**: a check-up, an unlock history and a way to test a backup without restoring it
- **Accent colours**
- **Fixed**: Settings and lists keep their place when you come back from another page; auto-lock no longer cuts in while you draw, type, record or play something, and a drawing that is interrupted opens again after unlocking; opening TAZ from a shortcut no longer stacks a second copy; the New button is read out by TalkBack

> The note widget can be read while TAZ is locked. Locked notes and notes in locked folders are never shown there, and opening the decoy vault or erasing TAZ empties it.

## New in 2.6
- **Better sketches**: pinch to zoom, pages that grow as you write, a highlighter, and hold still at the end of a stroke to snap it into a straight line, circle or box
- **Draw on photos**: mark up a photo in a note, or an image in Files (saved as a new copy, the original is kept)
- **Links between notes**: type `[[` to link another note; each note lists the notes that link to it
- **Better checklists**: drag to reorder, swipe to delete (with Undo), ticked items move to the bottom (can be turned off)
- **Duplicate files**: Storage finds files stored more than once; you choose which copies go to the trash
- **Nicer autofill**: suggestions show each login's own icon and colour, and a cleaner Fill with TAZ screen

## New in 2.5
- **Draw in notes**: sketch or write by hand on plain, lined, grid or dotted paper, with pen, marker and eraser, undo and redo. Smooth with a finger or a stylus (palm rejection, stylus eraser). Tap a sketch to change it
- **Attach files** to notes and logins; the file stays in Files and removing the link never deletes it
- **Icons and colours** for folders and logins
- **Storage**: see what takes space and clear temporary files, unused note images or the trash
- **A new update screen**: shows what's new, the download size and progress, and walks you through installing
- **More private**: items in locked folders stay hidden in the trash, the move picker and reminder notifications

## New in 2.1
- **A calmer look**: Notes, Passwords and Files show a title, one search bar and your things. Sort, filters and list or grid view sit behind the button in the search bar
- **Folders inside folders**: folder cards show what they hold; each folder's ⋯ menu has New subfolder, Rename, Move and Delete, and New works inside any folder
- **Grid view**: notes as coloured cards, files as image previews (made in memory only, never saved, forgotten when TAZ locks; items with their own lock never get a preview)
- **Undo** after moving or trashing, and selection actions in a bar at the bottom
- Password health, the generator and two-factor codes moved to the Passwords ⋯ menu; Settings is split into Security, Appearance, Passwords and autofill, Backup and transfer, and Organise
- Sort order, view and "tags in the list" are remembered per page

## New in 2.0
- **Autofill** in apps and browsers, with keyboard suggestions, remembered apps and two-factor codes filled in
- **Two-factor codes (TOTP)**: scan a QR code, import from Google Authenticator, see all codes in one place
- **Import** from Chrome, Firefox, Bitwarden, KeePass, 1Password, Proton Pass and Dashlane; **CSV export**
- **Passkeys** on Android 14+ (experimental), included in encrypted backups since 3.1
- **Encrypted files**, photo location removed on import, per-item and per-folder locks, duress passcode with a decoy vault, erase after wrong passcodes, alerts after wrong passcodes, lock on screen off, disguised app icon, Lock TAZ tile
- **Password history**, passphrase and username generators, commonly-leaked check, duplicate finder and merge
- **Automatic encrypted backups** to a folder you choose, and a printable emergency sheet
- **Notes**: reminders, version history, templates and an archive for notes you want out of the way; reminders for expiring cards and old passwords
- **Capture into the vault**: photos, videos, document scans (PDF) and voice notes, plus a built-in media player
- **Share a login by QR code** between two phones, a home-screen widget, tablet two-pane layout and wallpaper colours
- Permissions: camera (QR codes, capture), microphone (voice notes, video) and notifications (reminders), each asked when first used. Internet is used **only** when you tap *Check for updates*; the same permission lets *Move to a new phone* connect two phones on your own Wi-Fi (Android 17 asks for this first)

## Features

### 🔍 Search everything
- One search across **notes, logins, files and folders**, from the search button on every list
- Every word you type must match (any order, upper/lower case ignored); results are grouped by type, with the match **highlighted** and a snippet showing where it was found
- Filters: type, favourites, tags, folder (including subfolders) and date modified
- Searches note text, usernames, websites, login notes, custom field names, file names, descriptions, keywords and tags. **Passwords and hidden field values are never searched or shown**

### 🏷️ Tags
- Tag notes, logins and files, several tags per item; tags show as compact chips in lists and details
- Pick tags from a searchable list or create one on the spot; "Work", "work" and " WORK " are always the same tag
- Add tags to many items at once from multi-select
- Rename and delete tags in **Settings → Organise → Tags** (deleting a tag never deletes items)

### 📝 Notes
- Rich notes with **Markdown-style formatting**, a formatting toolbar and a read-only preview mode
- Insert **images** into notes (JPEG, PNG, WebP, GIF, up to 25 MB each)
- **Colour-code** notes with 12 soft colours that stay readable in light, dark and AMOLED themes; the colour tints the note in the list and in the editor
- **Pin** the important ones and mark **favourites**
- Organise with **folders inside folders**, shown as cards that say what they hold
- **Search inside note text**: every word you type must appear somewhere in the title, description or text (any order). Results show a snippet around the match with your words in bold
- Deleting a folder never deletes what's inside it; items move to the top level
- **Custom fields** on notes (text, number, date, link, email, phone, hidden secret, yes/no), stored encrypted

### 🔑 Passwords
- Store logins with service name, website, username, password and notes
- **Categories**: Login, Wi-Fi, Bank account, Payment card, Identity document, Software license, Secure note and Other, each with suggested fields, plus **your own categories** (Settings → Passwords and autofill → Login categories)
- **Custom fields** of ten types: add, rename, reorder, change type (only when the value fits), hide, show with the eye icon, and copy each one. Sensitive fields are hidden by default, and the password generator works on any secret field
- **Two-factor codes (TOTP)**: add a "Two-factor code" field and scan the site's QR code with the camera, read it from a screenshot, or paste the setup key. TAZ shows the live 6-digit code with a countdown, works with SHA-1/256/512, 6–8 digits and any period, and computes every code on the phone
- Custom fields are encrypted with the same Keystore key as passwords and included in encrypted backups
- Username, password and notes are **encrypted with AES-256-GCM**, with the key held in the **Android Keystore** and never leaving the device
- Show or hide a password with the **eye icon** inside the field
- Unsaved login forms survive switching apps and auto-lock (kept encrypted, never as plain text)
- Built-in **password generator** (8–64 characters, choose upper/lower case, digits and symbols, powered by `SecureRandom`)
- Search by website, group into folders, mark favourites
- **Password health check**: finds weak, reused and year-old passwords, entirely on your phone. Nothing is sent anywhere and no password is ever shown in the report
- Copied passwords are flagged as sensitive and **cleared from the clipboard automatically** (10 s to 2 min, your choice)

### 📁 Files
- Import any file into TAZ's private storage
- Rename files, add **descriptions and keywords**, favourite them and sort them into folders
- Automatic categories: images, videos, audio, documents, archives
- **Built-in viewer** for images, PDFs and text/code files; other files open in your preferred app
  - Images: pinch or double-tap to zoom, pan, fit or actual size, swipe through the images of the folder
  - PDFs: page counter, previous/next, go to page, zoom, fit to width or whole page
  - Text and code: monospace font, line numbers, indentation kept, wrap or scroll sideways
- Share or open files without leaving the vault workflow

### 🔒 Security & privacy
- **App lock** with a 4–16 digit passcode, hashed with **PBKDF2-HMAC-SHA256** (600,000 iterations, per-passcode salt)
- **Biometric unlock** (fingerprint / face) as an optional convenience
- **Auto-lock**: immediately, 30 s, 1 min, 5 min, 15 min, or only on restart
- **Brute-force protection**: increasing lockout delays after repeated wrong passcodes
- **Screenshot blocking** and a hidden preview in the recent-apps switcher
- **Overlay blocking**: other apps can't draw over TAZ, and the keyboard is asked not to learn from it
- **Offline by design**: TAZ never sends your data to a server. TAZ goes online only when you tap *Settings > About TAZ > Check for updates*, which asks GitHub for the latest release, verifies the download (checksum and signing key) and hands it to Android's installer. Your data is kept. *Move to a new phone* connects your two phones directly on your own Wi-Fi, encrypted from phone to phone, and never uses the internet
- Forgotten your passcode? An explicit *erase everything* reset lets you start fresh (there is no backdoor)

### 🪄 Autofill
- Turn it on in **Settings → Passwords and autofill**: TAZ then fills usernames and passwords in other apps and in browsers
- Logins are matched by website (same site only, so look-alike domains never match) or by the app's name; you can also search all logins
- When TAZ is locked, tapping a suggestion opens TAZ's lock screen first, using the same auto-lock rules as the app
- After a sign-in, Android offers to **save the new login** or **update a changed password** (the old one is kept in the login, just in case)
- If the login has a two-factor field, the current code is copied for the next step

### 🔁 Move logins in and out
- **Import** from Chrome, Edge, Brave, Firefox, Bitwarden (CSV or unencrypted JSON), KeePass/KeePassXC, 1Password, Proton Pass, Dashlane and most other CSV files
- See what was found before anything is saved; logins already in TAZ are skipped, and folders, favourites, tags and two-factor keys come along
- **Export logins to CSV** in Bitwarden's layout, readable by most password managers. TAZ warns that the file isn't encrypted and asks for your passcode first

### 🗂️ Folders & selection
- Create folders and **subfolders** from New or a folder's ⋯ menu, and **move folders** into other folders (never into themselves)
- **Long-press to select** several notes, logins or files; Move, Trash and more appear in a bar at the bottom, with **Undo** afterwards
- Deleting a folder never deletes what is inside: its contents move up one level

### 🗑️ Trash
- Deleted notes, logins and files go to the **Trash** (Settings → Organise → Trash) and can be restored for **30 days**
- Items are removed for good after 30 days, or earlier with *Delete* / *Empty trash*
- Trashed items are not included in backups or spreadsheet exports

### ⚡ Quick note
- **Long-press the TAZ icon** on your home screen and choose **New note** or **Search**. TAZ still asks for your passcode first

### 💾 Backup, restore & export
- **Encrypted backup** to a single `.tazbackup` file, protected by a passphrase you choose
  (AES-256-GCM, key from PBKDF2-HMAC-SHA256, chunked & authenticated so tampering or truncation is detected)
- Backups are **portable**: restore after a reinstall or on a new phone (Settings has a step-by-step "Move to a new phone" guide)
- Backups include tags, categories and custom fields; backups made with TAZ 1.0 and 1.1 still restore
- Restore safely: a damaged, incomplete or wrong-passphrase backup never changes your current data
- **Export to spreadsheet (`.xlsx`)**: a readable index of your notes, files and login names/sites.
  Passwords, usernames and file contents are deliberately **never** included

### 🎨 Personalisation
- Themes: **System**, **Light**, **Dark** and **AMOLED** true black
- Four text sizes: small, default, large, extra large
- Bundled fonts (Poppins, Figtree, Nunito, Lora) that work fully offline
- Material 3 design built entirely with Jetpack Compose

## Requirements

- Android **8.0 (API 26)** or newer

## Built with

| | |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Storage | Room (SQLite), DataStore |
| Security | Android Keystore, AES-256-GCM, PBKDF2, BiometricPrompt |
| Export | [fastexcel](https://github.com/dhatim/fastexcel) |
| QR codes | CameraX, [ZXing](https://github.com/zxing/zxing) (both on the device) |
| Text in photos | [Tesseract](https://github.com/tesseract-ocr/tesseract) via tesseract4android (on the device) |
| PDF tools | [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) |

## Important notes

- **There is no recovery for a forgotten passcode or backup passphrase.** That is the price of having no cloud and no account. Keep your passphrase safe.
- Files you store in the vault are encrypted (since 2.0). Notes and the images inside them are encrypted too (since 2.9). Names of logins, files, folders and tags are encrypted too (since 3.0). Use encrypted backups when moving data.
- Back up regularly. Uninstalling the app or clearing its data deletes the vault.

## License

Released under the [MIT License](LICENSE). Bundled fonts keep their own licenses (SIL Open Font License); see **Settings → About TAZ** in the app. Tesseract, its English data and PdfBox-Android are under the Apache License 2.0.

---

<div align="center">Made by <a href="https://github.com/zero7goat">zero7goat</a></div>
