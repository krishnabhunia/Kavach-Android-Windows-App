# Kavach Desktop for Windows

## Next version (1.23.0, not released yet)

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
