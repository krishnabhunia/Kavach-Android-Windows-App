# Kavach Desktop for Windows

## Next version (1.24.0, not released yet)

### New

- **Update automatically** (Settings › Updates), ticked by default: one check of GitHub a day; a newer full release is downloaded in the background and installed with no wizard while the window is in the tray, minimised or unused for 5 minutes. A beta is never installed. Unticked: nothing happens by itself; Check for updates, **Update to vx.y.z** and Other versions work by hand. An install for all users keeps the button.
- The child's exact Kavach Kid version in the toolbar and in Children & devices, with build, built date and "updated itself on".

These two were built for 1.23.0, but the 1.23.0 release was published before they were merged, so 1.24.0 is the first release that has them.

### Changed

- Kavach Desktop shows its own version in two places only: the window title and Settings › Updates. A test (pull-request) build shows its full name in both, for example "Kavach Desktop 1.24.0-beta.95".
- The version beside the name in the main window is removed.
- Settings › About Us no longer shows the version; "Released on" stays, and the feedback mail still names the exact build.
- The Kavach Kid version shows only the version, with the beta name for a beta: "Kavach Kid 1.24.0" or "Kavach Kid 1.25.0-beta.412". It is red and bold when it is not the latest, and the default colour otherwise. The words "· Release", "up to date" and "behind" are gone; pointing at a red version names the newest release.

### Fixed

- The beta tag was shown in Settings › Updates only; every other place showed the bare number (#88).

## 1.23.0

### New

- Location map, live tracking: every point of the session is joined from Start to Stop by a solid blue line, with a green **S** at the start and a red ■ when it stops. The whole session is drawn, not just the latest 20 points. <!-- closes: #81 -->
- Location map, Locate now: one dashed red arc with an arrow runs from the last ping to the new location, labelled with the distance and the time between them (for example "2.2 km · 47 min"). The next Locate now replaces it, so only the last point → current point is ever shown.

### Changed

- Older locations are grey dots and are no longer joined by a dashed line.
- The distance line under the toolbar follows the mode: step and path while tracking, a trip summary once tracking stops, and distance plus time apart for Locate now. It says "Same place" when the new fix is inside the last ping's accuracy circle and "First location for this phone" when there is nothing to compare with.
- A finished tracking trail stays on the map, slightly faded, until the next Locate now, Start tracking or a child switch. A Locate now answered during tracking is added to the trail instead of drawing its own arc.

## 1.22.0

### New

- Select All calls, Incoming, Outgoing or Missed in one click. Search works alongside your selection. <!-- closes: #78 -->
- Resize the Time column as well as the other five columns. Double-click a divider to fit, or use **Reset widths** to restore the default layout.

### Changed

- Missed shows only missed calls. Rejected calls, blocked calls and voicemail remain in All calls.
- **Copy table** shows a row count and copies the six headers once, followed by the calls in expanded date groups. Narrowing a column keeps its full values available for copying.
- The Calls search and filter reset when you switch accounts or phones.
