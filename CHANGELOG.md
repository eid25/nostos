# Changelog

## v3.2 (versionCode 23)

Fixed

- App rows in the list show the real data size again. It is measured with `du` on both `/data/user/0/<package>` and `/data/user_de/0/<package>` and added together; before, one folder was missed and the value could stay empty.
- Backup size now has two sources: the value recorded in `meta.txt`, and a measurement of the archive files themselves when the metadata has none.
- While a size is still being measured the row says "Measuring…" instead of an ellipsis, and the list refreshes as each value arrives. All measuring runs off the main thread.
- `sizeText` can no longer return a placeholder for a zero or negative size.

## v3.1 (versionCode 22)

Changed

- App rows are two lines, matching the design: name, protection state and the relative time of the last backup on the first line; data size, backup size and version on the second.
- The package name is no longer shown in the list, only on the app detail screen.
- Rows in "Recoverable" show the backup size and its date.

## v3.0 (versionCode 21)

New

- **System data is encrypted.** The files are staged into the app cache, packed, sealed with AES-256-GCM using a PBKDF2-HMAC-SHA256 key (120,000 rounds, random salt and IV per backup) and written as a single `.nst` file with mode 0600. Only the sealed file reaches storage.
- The first time, a warning explains that losing the password means losing the copies, and the password is shown once so it can be saved. Only a salt and a 16-character verifier are kept.
- Every system data restore asks for the password and checks it before writing anything. A wrong password changes nothing on the device.
- The system data screen marks the newest copy as encrypted and explains what happens to the files.
- Leftover unencrypted system snapshots from 2.9 are detected and offered for deletion.

## v2.9 (versionCode 20), first public release

New

- **System data section.** Backup and restore for SMS/MMS (`mmssms.db`), call log (`calllog.db`), contacts (`contacts2.db`), Wi-Fi config (`WifiConfigStore.xml`), Bluetooth config (`bt_config.conf` / `bt_config.xml`) and the three `settings` tables (`system`, `secure`, `global`). Each section can be restored on its own, or all at once.
- Each system data backup writes an `index.txt` that records what was captured (`OK=`) and what is not present on the ROM (`MISS=`). The screen shows that per item, so nothing fails silently.
- Restore stops the affected provider (`telephony`, `contacts`) or turns Wi-Fi and Bluetooth off, writes the data, restores owner, mode and SELinux context from the live files, then turns the radios back on.
- A full safety snapshot is taken automatically before any system data restore.
- A red warning banner at the top of the system data screen.

Full permission capture

- Runtime permissions, AppOps (written to `appops.txt` in each backup), battery optimisation exemption, notification permission and enabled accessibility services are recorded with every backup and re-applied on restore. Accessibility services are added to the current list instead of replacing it.

Icon

- New legacy icon at all densities, plus an adaptive icon with a monochrome layer for Material You.

Included from earlier builds

- App data backup and restore with owner, mode and SELinux context.
- Safety snapshot before any restore, last two kept, with a restore button on the app detail screen.
- Checksum per backup and a weekly verification job.
- Pin a backup; pre-update and pre-restore snapshots are marked and kept.
- Browse a backup and restore a single file or folder.
- Scheduled backups with an exceptions list.
- Quick Settings tile.
- Arabic and English, following the device language.

The KernelSU module (`nostos_autobackup` v1.0) ships with this release. It runs one backup pass a day as root, writes the same `meta.txt` format as the app, and is configured in `/data/adb/nostos/nostos.conf`.
