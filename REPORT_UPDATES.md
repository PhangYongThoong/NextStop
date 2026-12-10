# Report updates for the current version (NextStop 7.7)

The project grew beyond the starter report. Here are the report sections to change, with text you can paste.
**Version 4.0 replaced the six JPPHB routes with the NextStop loop.** Where an older section below still talks about
routes AB/BA/C/D/13/E, timetables, changing buses or `InvalidRouteException`, use the 4.0 text instead.

## Cover page
- **Frontend tool:** `Responsive website (HTML/CSS/JavaScript, Leaflet map) served by the Java backend`

## 1.1 Project overview: add after the first sentences
> NextStop replaces fixed-schedule departures with a **continuous two-way loop**: six buses (three on loop A, three on
> loop B, the same stops in the opposite order) circulate through 20 UM stops from 7:30 AM to 10:00 PM. Each bus keeps its direction's stop order
> but only stops where a passenger is waiting or getting off, and the driver is offered a shortcut when the stops in
> between are empty. Every booking goes to the bus, in either direction, that gets the student to the destination
> soonest. The app
> keeps UM's service rules (no service on weekends or during Friday prayer, 12:30–2:30 PM).

## 3.5 How the frontend connects to the backend (required by the brief, paste into the report)
This replaces every older "how the frontend(s) connect" text below (4.8, 6.5 and the 3.5 Frontend paragraph mention the
Swing GUI, `ConsoleMenu` or admin screens, which no longer exist).

> **How the frontend connects to the backend.** NextStop runs as one Java program. `WebServer` uses the JDK's built-in
> `HttpServer`/`HttpsServer` (no external libraries) and does two jobs: it serves the website files (HTML, CSS,
> JavaScript) to the browser, and it answers API requests under `/api/...`. When a user acts, for example books a ride,
> the JavaScript sends an HTTP request with `fetch()`, such as `POST /api/passenger/book` with the pickup and drop-off
> stops. `WebServer` checks the login token and calls the matching `TransitSystem` method, here `bookRide()`. That method
> applies the business rules, chooses the bus with Dijkstra's algorithm, and saves the result to the `.txt` files through
> `FileManager`. Java then builds the reply as JSON and sends it back, and the JavaScript only displays it. If a rule
> fails, Java throws a custom exception (for example `BusFullException` or `ServiceUnavailableException`); `WebServer`
> catches it and returns an error reply, which the website shows as a dialog. Every screen asks `GET /api/state` every
> 2 seconds, so buses and bookings update live.
>
> Browser ⇄ HTTP/JSON ⇄ `WebServer` ⇄ `TransitSystem` ⇄ `.txt` files

**Figure (diagram for the report):**
```
Browser (HTML/CSS/JS + Leaflet map)
        |  fetch('/api/passenger/book', pickup, dropoff)    <- HTTP request
        v
WebServer.java  (JDK built-in HttpServer / HttpsServer, no external library)
        |  checks the login token, reads the form data
        v
TransitSystem.java  bookRide()  -> business rules, Dijkstra, picks the bus,
        |                          throws custom exceptions (BusFullException...)
        v
FileManager.java  -> saves bookings.txt / buses.txt ...
        |
        ^  reply: JSON built by hand in Java  {"booking":{...}}
Browser shows the ticket and map; asks GET /api/state again every 2 seconds
```

**Code example (one booking, end to end), for a code figure or the presentation:**
1. Frontend, `web/app.js`: `const r = await Api.call('/api/passenger/book', { pickup: pickupId, dropoff: dropoffId });`
   (`Api.call` in `web/common.js` does the `fetch()` and adds the login token in the `X-Token` header.)
2. Server, `WebServer.handleApi()`:
   ```java
   } else if (path.equals("/api/passenger/book")) {
       Booking bk = system.bookRide(id, param(data, "pickup"), param(data, "dropoff"));
       sendJson(ex, 200, "{\"booking\":" + bookingJson(bk) + "}");
   ```
3. Backend logic: `TransitSystem.bookRide()` applies the rules, saves the files and throws exceptions when a rule fails.
4. Reply: `WebServer.sendJson()` writes the JSON back to the browser.

**Presentation (one line):** "The website never makes decisions. It sends a request, Java decides everything and replies
in JSON, and the page just shows it. Book a ride on the phone and the driver's laptop updates within 2 seconds."

## New in 7.7: buses never "fly" on the map
- Every map move uses one steady pace along the roads; in simulation a bus on a long shortcut waits until it would have
  arrived. Missed updates are joined by the shortest road path, never a straight line.

## New in 7.6: route picker stays put
- The route picker's menu opens under the button (right-aligned), so the button stays in the corner.

## New in 7.5: small fixes
- My trips: "Show all" / "Show fewer" button under the list. Driver route picker in the top-right corner.

## New in 7.4: simpler driver page, cleaner log-in, slower bus moves
- Drivers: Profile tab (settings, My bus, End shift, log out); Drive card with one load line; Loop tab removed for drivers.
- Log-in page is always light, without language / theme buttons.
- Map animation speed depends on the distance (8 ms per metre, 3-13 s), with a smooth start and stop.
- **Screenshot to add:** the driver Drive card and driver Profile.

## New in 7.3: first-time guide, Profile tab, smoother bus moves
- **Guide:** a passenger-only tour in JavaScript (`startTour()`); seen once per account (browser storage), replayed with ❓.
- **Profile tab** replaces Trips: profile card, language and dark-mode settings, trips, recovery code, log out.
- **Bus animation:** `LoopBus.lastLeg` holds the stop IDs of the road driven on the last move. `driveToNextStop()` sets
  it to `shortestPath()` on a shortcut or `loopPath()` on the normal route; passing an empty stop in simulation sets the
  two stops. `/api/state` sends it as `leg`, so the map animates along each road instead of a straight line.
- **Screenshots to add:** one step of the guide, and the Profile tab.

## New in 7.2: map on the Loop page
- The Loop page draws the chosen loop (A or B) on its own small Leaflet map from `drawPath` (the lap along the roads,
  worked out in Java), with its stops and active buses, above the stop list.
- **Screenshot to add:** the Loop page with loop A's map.

## New in 7.1: cleaner maps
- The route picker is hidden for passengers (both loops always shown as thin lines; tapping a line no longer filters).
  Pickup / drop-off pins and the walking line are cleared for drivers and on logout.

## New in 7.0: simpler passenger page
- **Compare Nearby Stops removed.** `compareStops()`, `bestOptionFrom()`, `parseWalk()`, the `StopOption` class and
  `/api/passenger/compare` were deleted. Class count: **26** (17 core, 8 exceptions, `WebServer`). Leave out business
  rule 17 and any older mention of Compare Nearby Stops.
- **Ticket progress.** `bookingJson` sends `busAt`: for a BOARDED booking, the position of the bus's current stop in the
  trip's stop list (`tripPath`). The ticket folds the stops before it into "✓ Passed: …" and marks the bus's stop.
- **GPS passes empty stops.** `updateGps()` now also moves `currentStopId` to a SKIP stop when the bus is within 50 m of it
  (before the next required stop), as `simulateStep()` already did, so "stops away" and the live ETA follow the bus.
- **Simpler wording and layout:** one big "what to do now" line with four progress steps on the ticket, one recommended
  bus on the booking sheet, plain status names (BOOKED, ON BOARD, DIDN'T COME, NO STOP).
- **Screenshot to add:** the on-board ticket showing "✓ Passed: UM Central" and "🚌 bus here".

## New in 6.9: unconfirmed riders on the driver card (rule 24, addition)
- `unconfirmedList(bus)` returns the bus's riders that the camera check could not place: BOARDED and unconfirmed (state
  WAIT, or ASK while "Getting off at X?" is being asked), BOARDED and confirmed by answering (OK), and NO_SHOW for 2 minutes
  after no answer (`Booking.noShowAt`). `/api/driver/queue` sends them as `unconfirmed`, and the driver card lists each
  with name, booking ID, pickup, drop-off and what is happening, so the driver knows which stop may not be needed.
- **Screenshot to add:** the *Unconfirmed riders* card with one rider being asked and one waiting.

## New in 6.7: the bus moves by itself
- The driver's **"Drive to next required stop"** button was removed (and `/api/driver/next`). `driveToNextStop()` is now
  called only by `simulateStep()` (simulation mode, one stop every 15 s, for buses without live GPS) and `updateGps()` (live GPS,
  within 50 m of the next required stop). The driver card says which one is on.
- The 6.6 waiting rule ("leave as soon as everyone is on", `waitingFor`, `missedTheBus`) was removed: the driver never
  waits, and no-shows are found by the camera check (rules 23-24). Rules 28-29 below stay.

## New in 6.6: punctual shortcuts (business rules 28-29), no text menu
- **Text menu removed.** `ConsoleMenu` was deleted and `Main` starts the website directly. Class count: **27** (18 core,
  8 exceptions, `WebServer`). Where the 6.5 notes below say 28 classes or "and `ConsoleMenu`", leave those out.
- **28. Promise the earliest time.** `fastestEtaMinutes(bus, stop)` follows the driver queue's required stops in order and,
  on each part, uses the shortest road whenever the driver would be offered a shortcut (`along − shortest ≥
  getMinShortcutKm()`, the same test as `shortcutOffer`). `bookRide()` and `assignWaitingLegs()` save
  `beBy = now + fastest` in the booking (new 11th field in `bookings.txt`). The ticket shows "Be at X by HH:MM" and the
  usual arrival range (`arrivalRange`: fastest … along the loop).
  > Why: a shortcut can never make the bus earlier than the promise, so it saves real time for everyone on board instead
  > of making the bus wait for a timetable. The cost is that a student may wait a few minutes at the stop when the driver
  > does not take the shortcut.
- **29. Bus coming early.** `checkEarlier()` runs every 5 seconds (in `tickChecks`). If `now + fastestEtaMinutes` is at
  least a minute before `beBy`, `beBy` moves earlier and the booking's `earlyCount` goes up; the website pops up "Your bus
  is coming early: be at X by HH:MM" once per change.
- **Screenshots to add:** the ticket with "Be at KK9 by 08:35"; the "coming early" pop-up; the driver card in
  simulation mode ("🤖 the bus moves to the next required stop by itself").

## New in 6.5: website only (replaces every Swing part below)
The Java Swing GUI and the `nextstop` package (Member 2's module, used only for the Swing shortcut map popup) were removed.
Where an older section below mentions Swing, `AppFrame`, `LoginPanel`, `DashboardPanel`, `PassengerPanel`,
`DriverPanel`, `Theme`, `ShortcutMapBridge` or the `nextstop` classes, use this instead:
- **Class count (2.1 / 2.2):** "The project has **28** classes in one package, `smarttransit`: 19 core classes, 8 custom
  exceptions and 1 web server class (`WebServer`)."
- **Polymorphism (2.3):** `CampusUser` → `StudentUser` / `DriverUser` (`getRole()`, `getDashboardTitle()`, menus) and
  `LoopBus` → `StandardLoopBus` / `ExpressLoopBus` (`getSpeedKmh()`, `getMinutesPerStop()`, `getMinShortcutKm()`).
  The `DashboardPanel` hierarchy no longer exists.
- **Exceptions table (3.3):** where a row says "caught in `PassengerPanel` / `DriverPanel`", write "caught in `WebServer`
  (error reply → dialog on the website) and `ConsoleMenu`".
- **How the frontend and backend connect (3.5):** see the section "3.5 How the frontend connects to the backend" at the top.
- **Team credit (suggested):** "The shortcut advisory design and the road-network data tools (`tools/RoadDistanceTool`,
  `tools/RoadGeometryTool`) came from Member 2; the website shows the advisory on the live map."
- **Run (user guide):** `run.bat` → press Enter → open the address shown in a browser (or the team's Tailscale Funnel link, e.g. `https://nextstop.<tailnet>.ts.net/`).

## New in 6.4: 20-stop loop, arrival times, wrong bus (business rules 25-27)
- **Loop (update section 1 and the stop list):** UM Central → KK3/KK4/KK7 → APM → KK8/KK10 → API → KK11 → KK5 → KK12 → KK1
  → PASUM → Faculty of Engineering → International House → Flat SS17 → SK Sri Damai → PJ220 Happy Mansion → Gate A → PJ233
  Shell 17/22 → Perumahan Seksyen 16 → KK13 → KK9 → UM Central (B in reverse); 20 stops, 13.9 km per lap.
  > KTM Angkasapuri, Pantai Permai and Bangsar South were removed. They made up 7.9 km of the 21.8 km lap but only about 6%
  > of trips, and RapidKL T789 already connects UM with Bangsar South and Pantai Hillpark. NextStop focuses on the campus
  > and student housing; the website tells off-campus travellers to use RapidKL. (Check current RapidKL routes on MyRapid
  > before quoting them.)
- **25. Time per stop only where the bus stops.** `etaMinutes(bus, route)` adds the bus's time per stop (1 min, express
  0.5) only for stops on the way with a booked pickup or a drop-off for that bus (`busStopsAt`). Average trip over all
  380 stop pairs: 18 min (was 28 min with the old loop and old rule).
- **26. Which bus to book.** For every active bus serving the trip, `tripTimes()` gives {wait, ride, arrival}. `pickBus()`
  takes the bus that arrives first, unless a bus that comes sooner arrives less than `WAIT_SAVING_MIN` (10) minutes later:
  then the passenger takes the sooner one instead of waiting. `bookRide()` (through `chooseBus`) and `tripOptions()` use the
  same rule, so the recommended line on the booking screen is always the bus the booking gets.
- **27. Wrong bus.** `otherBusAtPickup(booking)`: while a booking is CONFIRMED and its bus is not at the pickup, another
  active bus there is reported and the passenger is warned. Bus codes are unique (`newBusCode`), so
  `findBusByCode(code)` tells which bus a passenger is on. `switchBus(passenger, code, plate)` cancels the old booking
  (frees the reserved seat, or corrects the on-board count if it had been boarded automatically), creates a BOARDED booking
  on the bus they are on with the same drop-off (checked in when they used the code), so that bus stops for them.
  `switchAdvice()` checks if getting off at the next stop and taking another bus saves at least 10 minutes;
  `getOffAt()` then moves their drop-off to that stop. Errors: unknown code, own bus, bus already at the drop-off
  (`InvalidInputException` / `InvalidStopSelectionException`).
- **Screenshots to add:** the A/B lines with the green recommendation; the "not your bus" warning; "Got on a different
  bus?"; "Switched to WVA 3456" with the faster option.

## New in 6.3: check-in and no-show (business rules 23-24)
- **Business rule 23 (check-in).** Passengers waiting at a stop are boarded automatically when the bus arrives, so the
  system needs to know who really got on. While the bus is at the pickup:
  - the phone's location is sent to `reportPresence()`; within **50 m** of the stop the passenger is checked in
    automatically (✓);
  - or the passenger taps **"I'm on the bus"**: with location, `checkIn()` accepts it within 80 m and otherwise throws
    `InvalidInputException` ("You seem to be 600 m from KK9"); without location, they type the **4-digit bus code**
    shown on the driver's screen (a new code at every stop, so a code cannot be shared from somewhere else).
  The driver sees each passenger who boarded at the stop as ✓ (checked in) or ⚠ (not yet).
- **Business rule 24 (camera decides, not the driver).** The driver can no longer mark no-shows one by one. Only when the
  CCTV / AI camera counts **fewer** people than the tally (`updateOccupancy` → `startBoardingCheck`):
  1. the ⚠ passengers are asked "Your bus is leaving X. Are you on the bus?" for **30 seconds**;
  2. `tickChecks()` then compares: if the ⚠ passengers left are **no more than the missing people**, the driver gets one
     button, **"No-show these N"** (`noShowSuspects()`); if there are more ⚠ passengers than missing people, nobody can tell
     who is missing, so they become **unconfirmed**; if everyone checked in, it is noted as a camera error;
  3. an unconfirmed passenger's drop-off still counts as demand. When it becomes the bus's **next required stop**, the
     passenger is asked "Are you getting off at KK9?" for 30 seconds. Yes → a normal STOP. No answer → `NO_SHOW`, the stop
     drops out of the queue, and only then can a shortcut be offered (`shortcutOffer()` waits for the answer; the driver
     sees "⏳ Checking a passenger for KK9… shortcut after this check").
  If the camera count matches the bookings, nothing happens: a passenger who missed the bus is their own responsibility.
  A no-show from the camera check does not lower the on-board count again, because the camera count already did.
  Simulated riders count as checked in.
- **Key methods (add to 3.2):**

| Method | Explanation |
|---|---|
| `reportPresence(passengerId, lat, lon)` | Distance from the phone to the pickup (`metresBetween`); within 50 m sets the check-in to LOCATION |
| `checkIn(passengerId, lat, lon, code)` | "I'm on the bus": location within 80 m, or the bus code; otherwise `InvalidInputException` |
| `startBoardingCheck(bus, missing)` | After a camera count: asks the riders who did not check in (30 s), or notes MATCH |
| `tickChecks()` | Ends the 30-second questions: READY (one tap) / UNCONFIRMED, and asks or no-shows unconfirmed drop-offs |
| `noShowSuspects(driver)` | The one-tap no-show, only allowed in the READY state |
| `confirmDropoff(passengerId)` | An unconfirmed rider answers "yes, I'm getting off at X" |

- `Booking` gets fields that are not saved: `checkIn`, `distanceMetres`, `unconfirmed`, `askType`, `askDeadline`.
  `LoopBus` gets `busCode` and the stop's check (`checkPhase`, `checkMissing`, `checkDeadline`, `checkCount`).
  `markNoShow()` (rule 15, driver taps No-show per passenger) is removed; rule 15 now reads "a passenger becomes `NO_SHOW`
  through the camera check (rule 24)".
- **Screenshots to add:** the driver's card with the bus code and ✓/⚠; the passenger's "I'm on the bus" and code entry;
  "Are you on the bus?"; the driver's "No-show these 1" button.

## New in 5.9: full-bus rule, trip pins, walking route
- **Business rule 22 (full bus):** when on board + reserved seats reach capacity, the driver screen shows "FULL · booked
  passengers only" and the driver lets on only passengers with a booking for that bus. Registering on board is never
  refused (the passenger is already on the bus); the on-board count rises by one, capped at the capacity.
- **Walking route:** new class **`WalkRouter`** (Entity/helper): `route(fromLat, fromLon, toLat, toLon)` calls the
  OpenStreetMap foot-routing service with `HttpURLConnection`, parses `"distance"` and `"coordinates"` with `indexOf`/
  `substring`/`split` into a `double[][]`, and falls back to a straight line x 1.3 when offline. Walking speed 80 m/min.
- **Screenshots to add:** the ticket with 📍 pins and the dotted walking line; the driver's FULL sign.

## New in 5.6: on-board registration (business rule 21)
- **21. Riders without a booking must register on board.** Stop-skipping and shortcuts only know where *booked*
  passengers get off, so a rider without a booking could have their stop skipped. When a passenger opens the website
  without an active booking, it asks whether they are on a bus; if yes, they choose the bus and their drop-off and
  `registerOnBoard()` creates a BOARDED booking (pickup = where the bus is). Checks: one active booking per passenger
  (`DuplicateBookingException`), the bus exists and is in service (`InvalidInputException`), the drop-off is on the
  bus's loop and not the current stop (`InvalidStopSelectionException`). There is no "bus full" check: the passenger is
  already on the bus, so the on-board count just goes up by one (capped at the capacity, as the camera may have counted them).
  The question appears at every log-in (and each time the site is opened) unless the passenger has an active booking. The CCTV cross-check still flags riders who never register.
- Good for the video's error-handling part: choose the stop the bus is at, or register while you already have a booking.

## New in 5.0: CCTV cross-check and demand forecast (AI analytics from the overview)
**Business rules (add):**
- **19. CCTV cross-check:** when a camera count arrives (phone AI camera or simulated CCTV), it is compared with the
  bus's boarding/alighting tally (the on-board number since the last camera reading). A difference of
  `CCTV_TOLERANCE` (3) or more is flagged: more people means riders without a booking, fewer means someone got off
  early or is hidden from the camera. The camera count then becomes the new on-board number.
- **20. Demand forecast:** an hour is a peak hour when it has at least 3 bookings and at least 1.5 times the average of
  the hours that have bookings. For each peak (busiest first) the system names the busiest pickup stop and recommends
  starting an extra bus there 15 minutes before; in the hour before a peak it shows *PEAK SOON*; any stop with
  `CROWDED_STOP` (5) or more people waiting is shown as *CROWDED NOW*.

**Key methods (add):** `updateOccupancy()` (cross-check), `cctvMismatch()`, `bookingsByHour()` (int[24] counts),
`peakHours()` (insertion sort on a plain array), `busiestStopInHour()`, `demandForecast()`; `simulateCctv()` uses
`OccupancySensorSimulator` (Member 3) to fake camera readings with walk-on riders in simulation mode.

**Screenshots to add:** the camera card with a CCTV warning, the Demand forecast card on Dispatch.

## New in 4.8: how the frontends connect to the Java backend (OUTDATED: use "3.5 How the frontend connects to the backend" at the top)
> Both frontends use the same Java backend object, `TransitSystem`. The Swing GUI calls its methods directly in the same
> program. The website is served by `WebServer`, a Java class built on the JDK's own `HttpServer`/`HttpsServer`. The
> browser sends requests such as `POST /api/passenger/book` (pickup and drop-off), `POST /api/passenger/options` or
> `GET /api/state`; `WebServer` calls the matching `TransitSystem` method (`bookRide()`, `tripOptions()`, ...) and returns
> the result as JSON that we build by hand. All business rules, routing (Dijkstra, including the paths drawn on the map),
> file storage and exceptions run in Java. The website only displays the results and refreshes every 2 seconds.
> (The phone's camera counts people in the browser and sends only the number; the seat and capacity rules are in Java.)

## New in 4.7: loop order (update the 22-stop list in the report)
> The loop runs UM Central → KK3/KK4/KK7 → APM → KK8/KK10 → API → KK11 → KK5 → KK12 → KK1 → PASUM → KTM Angkasapuri →
> Pantai Permai → Bangsar South → Faculty of Engineering → International House → Flat SS17 → SK Sri Damai → PJ220 Happy
> Mansion → Gate A → PJ233 Shell 17/22 → Perumahan Seksyen 16 → KK13 → KK9 → UM Central (bus A; bus B drives it in
> reverse). KK1 comes before PASUM and Faculty of Engineering right after Bangsar South because, on the real road network,
> Bangsar South connects back to campus through Faculty of Engineering. With the original order the bus had to drive back
> through Pantai Permai, KTM and PASUM to reach KK1; with this order no stop is passed twice in a lap.

## New in 4.1: passenger time (evidence for SDG 11)
Paste into the results / discussion section:
> To check that NextStop really shortens waiting, every bus keeps a driving clock: the minutes it has driven (distance ÷
> its speed) plus the time at each stop it serves. When a passenger boards, the minutes since their booking are added to
> the average wait; at the drop-off, the ride time is recorded together with the time the same ride would take on a bus
> that stops at every stop. With a fixed 30-minute timetable a student who arrives at a random time waits 15 minutes on
> average (half the interval). In our simulation (400 steps, about 160 trips) the average wait was **about 6.5 minutes** with
> shortcut advisories (15–18 without them), and the average ride **about 9 minutes** instead of **about 20 minutes** stopping
> everywhere. The simulation has light demand, so real waits at peak hours would be longer; the measurement code is the
> same, so the numbers can be checked with real bookings.

- **Roles:** the driver's website has 3 tabs: Drive, **Dispatch** (fleet, KPIs, passenger time, charts, AI advisor,
  report) and Loop. Drivers no longer see all bookings, only their own bus's passengers (privacy). Demo mode, simulation
  and shortcut switches are under "⚙️ Demo settings" as testing tools.
- **Key methods (add):** `driveToNextStop()` now advances `LoopBus.addDriveMinutes(km ÷ speed × 60 + minutes per stop)`;
  `getAverageWait()`, `getAverageRide()`, `getAverageFixedRide()`; constant `FIXED_SCHEDULE_WAIT = 15.0`.
- **stats.txt (adds):** `WAIT_TOTAL`, `WAIT_COUNT`, `RIDE_TOTAL`, `FIXED_RIDE_TOTAL`, `RIDE_COUNT`.
- **Screenshot to add:** the Passenger time card on the Dispatch tab after running the simulation.

## New in 4.0: NextStop loop (paste into the matching sections)

**Business rules (replace rules 4 and 11, add 17 and 18):**
- **4. Bus choice:** among active buses with a free seat on a loop serving both stops, choose the one with the earliest
  arrival at the drop-off = minutes to reach the pickup along its loop + minutes of the ride (`chooseBus`). If the
  nearest bus is full, the booking is reassigned and the note says so.
- **11. Loop:** both directions serve every stop, so any two different stops can be booked (`ShuttleRoute.servesTrip`);
  a passenger may ride through UM Central. Same pickup and drop-off throws `InvalidStopSelectionException`.
- **17. (Removed in 7.0.)** Compare Nearby Stops was taken out to keep the passenger page simple.
- **18. Bus types:** an express bus (`ExpressLoopBus`) drives at 24 km/h, loses 0.5 min per stop and is offered
  shortcuts that save at least 0.5 km; a standard bus (`StandardLoopBus`) 20 km/h, 1 min per stop, 1 km.

**2.2 Class descriptions (new or renamed rows):**

| Class name | Type | Purpose / responsibility |
|---|---|---|
| CampusUser (abstract) | Entity | Was `User`. Parent of every account: ID, name, salted SHA-256 password, abstract `getRole()`, `getMenuOptions()`, `getDashboardTitle()`, `toFileString()` |
| StudentUser | Entity | Was `Passenger`. Adds matric number and the recovery code |
| DriverUser | Entity | Was `Driver`. Adds the plate of the driver's own bus |
| LoopBus (abstract) | Entity | Was `Bus`. Plate, capacity, on board, reserved, status, current stop, loop direction; abstract `getBusType()`, `getSpeedKmh()`, `getMinutesPerStop()`, `getMinShortcutKm()`; `create()` makes the right subclass |
| StandardLoopBus / ExpressLoopBus | Entity | The two kinds of bus, each overriding the four abstract methods |
| ShuttleRoute | Entity | One direction of the loop (A: UM Central towards KK3; B: the opposite way, towards KK9): code, name and stop IDs in driving order |
| InvalidStopSelectionException | Custom exception | Was `InvalidRouteException`. Stops missing, identical or not connected |
| DataFileException | Custom exception | A broken line in a data file; `FileManager` skips the line with the file name and line number |

"The project has **32** classes in one package: 17 core classes, 8 custom exceptions, 6 Swing GUI classes and 1 web
server class."

**2.3 Polymorphism (add):** "`TransitSystem` only works with `LoopBus`. ETAs call `etaMinutes(bus, route)`, which uses
`bus.getSpeedKmh()` and `bus.getMinutesPerStop()`, and the shortcut advisory uses `bus.getMinShortcutKm()`, so a
`StandardLoopBus` and an `ExpressLoopBus` behave differently without any `if` on the bus type. `LoopBus.create()` reads
the type from `buses.txt` and returns the right subclass."

**2.4 Data files (changes):**

| File name | Format | Example line |
|---|---|---|
| routes.txt | `code\|name\|stop,stop,…` | `A\|A\|S01,S02,S11,S03,…,S22,S23` |
| buses.txt | `busId\|plate\|capacity\|onboard\|status\|currentStopId\|loop\|type` | `B03\|VKN 9012\|30\|0\|ACTIVE\|S16\|A\|EXPRESS` |

**3.2 Key methods (add):**

| Method | Explanation |
|---|---|
| `chooseBus(pickup, dropoff)` | For every active bus whose loop serves the trip: `etaMinutes(bus, busPath(bus, pickup)) + etaMinutes(bus, loopPath(loop, pickup, dropoff))`; the smallest with a free seat wins |
| `lapKm` / `headwayMinutes` / `nextBusMinutes` | Lap length (sum of `shortestPath` legs), lap time ÷ buses running, and the nearest bus's ETA at a stop, for the Loop page |

**3.3 Exceptions (add rows):**

| Exception | Thrown by | Caught by |
|---|---|---|
| `InvalidStopSelectionException` | `bookRide()` | `WebServer` (400 reply → dialog), `PassengerPanel`, `ConsoleMenu` |
| `DataFileException` | `FileManager.parseCheckedLine()` | `FileManager.loadFile()`: prints "skipped buses.txt line 7: …" and keeps loading |

**Screenshots to add:** the Loop page, and the booking sheet showing both directions.

## New in 3.1: shortcut advisories
- **Problem:** before 3.1 a bus always followed its route. It skipped empty stops but still drove past them, so a
  passenger going from stop 1 to stop 7 with nobody at stops 2-6 still rode the whole way round.
- **Business rule 16 (new): shortcut advisory.** The bus follows its route and skips empty stops by default. When the
  next required STOP is reached faster by the **shortest road** (Dijkstra, `shortestPath`) than along the route
  (`busPath`), and the saving is at least `MIN_SHORTCUT_KM` (1.0 km), the driver page shows
  "⚡ Shortcut available: saves X km (about Y min)" with **Take shortcut** and **Stay on route**. The driver decides.
- **Why it is safe:** the next required STOP is by definition the first stop in route order with anyone to pick up or
  drop off, so the route stops the shortcut misses have nobody waiting and nobody getting off. If someone books at one of
  those stops after the driver took the shortcut, that stop becomes the next STOP and the shortcut is cancelled
  automatically (the shortcut is tied to one target stop, `Bus.shortcutTo`).
- **Switch:** *Shortcut advisories* under Dispatch → ⚙️ Demo settings (web), a checkbox in the Swing Fleet tab, and menu option 11 in
  the text menu. Default ON. Saved as `SHORTCUTS=1` in `stats.txt`.
- **Stats:** `KM_SAVED` in `stats.txt`; new KPI "Km saved"; fuel saved is now
  `stopsSkipped x 0.05 L + kmSaved x 0.3 L` (`FUEL_PER_KM_LITRES`, our estimate). The report shows both.
- **Simulation:** simulated drivers take every shortcut offered. In a 300-tick test, advisories ON completed 88 trips
  and saved 222 km; OFF completed 78 trips.
- **New methods (`TransitSystem`):** `shortcutOffer(Bus)` returns `{route path, shortcut path}` or null,
  `answerShortcut(Driver, boolean take)`, `nextRequiredStop(plate)`, `drivePath(Bus, stop)`, `getFuelSaved()`.
  New endpoint `/api/driver/shortcut` (take=1/0).
- **Road data:** `seed/roads.txt` now has 31 extra shortcut roads (58 in total). They are **estimates** (straight line
  x 1.35). Re-run `RoadDistanceTool` and `RoadGeometryTool` on a laptop with internet to replace them with real road
  distances, then copy `data/roads.txt` to `seed/roads.txt`.

## New in 3.0: driver page - next stop card, no-show, voice announcements
- **Next stop card:** the top of the driver page shows the next STOP, its distance and time (`busPath` + `etaMinutes`),
  and **who boards and who gets off there**, by first name only (privacy).
- **Business rule 15 (new): no-show.** Passengers waiting at a stop are boarded automatically when the bus arrives. While
  the bus is still at that stop, the driver can mark a passenger who was not there as `NO_SHOW`: the booking gets the new
  status, the seat is freed (`onboard - 1`), a connecting trip waiting for it is cancelled, and the passenger's ticket
  says they missed the bus. Only the driver's own bus, only a BOARDED booking, only at its pickup stop
  (otherwise `InvalidInputException`). The route efficiency report counts no-shows.
- **Voice announcements:** the driver's phone reads out "Next stop, UM Central. 2 boarding, 1 getting off." in English or
  Bahasa Melayu, using the browser's built-in speech (no library, nothing sent to a server).

| Method | Explanation |
|---|---|
| `TransitSystem.markNoShow(driver, bookingId)` | Checks the rules above, sets `NO_SHOW`, frees the seat, cancels a waiting connection |
| `TransitSystem.bookingsAt(plate, status, stopId, byPickup)` | Bookings on a bus with a status at a stop, in a plain array (for the boarding lists) |

Data files: `bookings.txt` can contain the status `NO_SHOW`.

## New in 2.9: forgot password with a recovery code
- **Business rule 14 (new):** a passenger who forgets their password can set a new one with their **recovery code**.
  The code (12 characters from `SecureRandom`, without look-alike letters such as 0/O and 1/I) is shown **once** at sign-up
  and stored only as a salted SHA-256 hash, like the password. A used code is replaced by a new one. Five wrong codes in a
  row block resets for that account for 10 minutes, so codes cannot be guessed. The error message never reveals whether
  a user ID exists.

| Method | Explanation |
|---|---|
| `Passenger.newRecoveryCode()` | Makes a random code like `K7QM-2XPA-9RTD`, stores its hash, returns the code to show once |
| `Passenger.checkRecoveryCode(code)` | Compares the hash; spaces, dashes and lower case are ignored |
| `TransitSystem.resetPassword(id, code, newPassword)` | Checks the lock-out and the code, sets the new password (hashed), issues a new code. Throws `AuthenticationException` / `InvalidInputException` |
| `TransitSystem.createRecoveryCode(passenger)` | Gives a passenger a new code (after sign-up, or from *Trips → Recovery code*) |

- Data file: the `PASSENGER` line in `users.txt` has a 6th field, the recovery-code hash (empty if none).

## Fix in 2.5: one trip cannot pass through UM Central
Business rule 1 (valid route) now reads: *"…and one official route must take the passenger from pickup to drop-off
**within one trip**. Every trip starts and ends at UM Central (START/END on the JPPHB posters), so the drop-off must come
after the pickup in the route's stop order; UM Central also counts as the last stop. Otherwise the trip is booked with a
change of bus at UM Central."* Example: on Route BA, KK3/KK4/KK7 → KK5 is two trips (KK4 → UM Central, then UM Central → KK5).
Method: `ShuttleRoute.servesTrip(from, to)`; `routesServing()` and the bus choice in `bookRide()` use it.

## New in 2.4: no admin account, drivers run the fleet, AI camera
- **Roles:** only **Passenger** and **Driver** (`User` → `Passenger`, `Driver`). The `Admin` and `AdminPanel` classes are deleted,
  so the project has **28 classes** (14 core + 7 exceptions + 6 Swing + WebServer). Inheritance and polymorphism still work
  the same way: `getRole()`, `getDashboardTitle()`, `getMenuOptions()` and `toFileString()` are overridden by both subclasses,
  and `DashboardPanel` has `PassengerPanel` and `DriverPanel`.
- **Driver = driver + fleet manager.** The driver's text menu has 10 options and the Swing driver window has three tabs
  (My bus, Fleet & bookings, Report & AI). New methods:

| Method | Explanation |
|---|---|
| `addBusForDriver(driver, plate, capacity, route)` | Any driver can add a bus; if the driver's own bus is no longer in the fleet, the new bus becomes theirs |
| `removeOwnBus(driver, plate)` | **Fleet safety:** a driver may only remove their own bus (and only with no active bookings), otherwise `InvalidInputException` |
| `toggleOwnService(driver, plate)` | Start / end shift: puts only the driver's own bus in or out of service |
| `updateOccupancyFromCamera(driver, count)` | Receives the AI camera count from the driver's phone and applies the CCTV rules (whole number, 0 to capacity) |

- **AI passenger camera (replaces the manual CCTV simulator).** Paste into section 3.5/3.6:
  > The driver's phone runs the COCO-SSD object-detection model with TensorFlow.js inside the browser. Every 0.7 s it
  > counts the "person" detections in the camera picture, takes the median of the last five counts to avoid flicker,
  > and sends the number to the Java backend (`POST /api/driver/camera`), which updates the bus's on-board count and so
  > the capacity lock. Images are processed on the phone and never uploaded, which protects passengers' privacy. The
  > JavaScript libraries are part of the frontend, like Leaflet; the Java backend still uses no external libraries.
- Users file: the `ADMIN` line is gone; an old `ADMIN` line is skipped with a note when loading.
- Screenshot ideas: driver camera counting a group (with boxes), the Dispatch tab with "My bus", the Swing driver window tabs.

## New in 2.3 (summary for the report)
- **Business rule 11 (changed): trips with one change of bus.** If no route serves both stops but two routes meet at a stop
  (normally UM Central), the trip is booked as two bookings: the first leg is CONFIRMED on a bus, the second is `WAITING`
  (no bus yet). `assignWaitingLegs()` gives it the nearest bus with a free seat as soon as the first leg is COMPLETED.
- **Business rule 13 (new): passwords are hashed.** `User.hashPassword()` stores `sha256$salt$SHA-256(salt:password)`
  using `java.security.MessageDigest` (JDK, no library). `checkPassword()` compares hashes; old plain-text passwords
  are re-hashed at the next successful login.
- **Simulation mode** (`TransitSystem.simulateStep()`, run every 5 s by `WebServer`; buses move every 15 s since 6.8): simulated riders book random trips,
  and each bus moves one stop along its queue (SKIP stops are counted, STOP stops use `driveToNextStop()`).
- **Sessions survive a restart:** `WebServer` keeps only SHA-256 hashes of login tokens, in arrays, saved to `data/sessions.txt` for 7 days.
- **Website:** Bahasa Melayu / English switch (`web/i18n.js`), "bus is arriving" alert (vibration + sound),
  searchable stop picker with recent stops and map tap, insights charts for the admin, grouped buses on the map.

| Method | Explanation |
|---|---|
| `findTransferStop(a, b)` | Loops over all stops and returns one where a route serves (a, stop) and another serves (stop, b); UM Central is preferred |
| `assignWaitingLegs()` | For every WAITING booking whose first leg is COMPLETED, runs the same bus choice as `bookRide` (nearest, free seat, reassignment) |
| `simulateStep()` | One simulation tick: random demand, then every active bus without live GPS moves one stop |
| `User.hashPassword()` / `checkPassword()` | Salted SHA-256 with `MessageDigest` and `SecureRandom` |

Data files: `bookings.txt` has a 10th field (`nextLeg`) and the status `WAITING`; `users.txt` stores hashed passwords;
`stats.txt` adds `SIMULATION`; new `sessions.txt` (`tokenHash|userId|createdMillis`).
In section 7 (future improvements) remove "Hash passwords" — it is done.

## 1.3 Roles: update
- **Passenger:** "…book a ride on the website (phone or laptop); see the live map, an ETA countdown, the timetable of every route and a Friday prayer reminder."
- **Driver:** "…the queue follows the bus's official route; STOP / SKIP / SKIP: FULL; optional live GPS."
- **Admin:** "…the same app shows the transport-office screens (live map with KPIs, fleet and CCTV, bookings, report and AI). It also has a demo-mode switch."

## Business rules: add
11. **Official routes:** a booking is only valid if one official route serves both stops. Otherwise `InvalidRouteException` ("ride to UM Central and change buses").
12. **Service hours:** no bookings on weekends, during Friday prayer (12:30–2:30 PM) or outside 7:30 AM–10:00 PM, which throws `ServiceUnavailableException`. Demo mode (admin) turns this check off for testing.

Rule 4 now reads: "…the active bus **on a route serving both stops** with the shortest distance **along its route** to the pickup…"
Rule 6 now reads: "…the driver's queue follows the bus's official route order; stops with no pickups or drop-offs are skipped and counted."

## 2.1 Class diagram
- Add **ShuttleRoute** under TransitSystem ("stores in arrays").
- Add **WebServer** next to the Swing GUI box ("calls methods").
- Add **ServiceUnavailableException** to the exceptions box.

## 2.2 Class descriptions
"The project has **30** classes in one package: 15 core classes, 7 custom exceptions, 7 Swing GUI classes and 1 web server class." Add these rows:

| Class name | Type | Purpose / responsibility |
|---|---|---|
| ShuttleRoute | Entity | One official UM route: code, stop IDs in loop order, trip times and the stop each trip starts from |
| WebServer | UI (web) | JDK built-in HTTPS server. Serves one website for all roles and a JSON API that calls the same `TransitSystem` methods |
| ServiceUnavailableException | Custom exception | Booking on a weekend, in the Friday prayer break or outside service hours |

## 2.3 Polymorphism: add
"The website's tabs also come from the role: after login the server returns `user.getRole()` and `user.getMenuOptions()`, and the website shows the passenger, driver or admin screens."

## 2.4 Data files: changes
| File name | Format | Example line |
|---|---|---|
| routes.txt (new) | `code\|name\|stop,stop,…\|HH:mm@stop,…` | `13\|Route 13\|S01,S22\|07:30@S22,…,10:00@S01,…` |
| buses.txt (changed) | `busId\|plate\|capacity\|onboard\|status\|currentStopId\|routeCode` | `B02\|VAB 5678\|30\|6\|ACTIVE\|S02\|BA` |
| stats.txt (changed) | adds `DEMO_MODE=1` | |

## 3.1 Arrays: add
"`ShuttleRoute[] routes` with `routeCount` (starts at 20, doubles when full). Each route keeps its stops and trips in `String[]`. Login sessions in `WebServer` are two `String[]` arrays. The only non-array containers in the program belong to JDK APIs we call (the HTTP server's header object, `NetworkInterface`'s `Enumeration`, the thread pool and the Swing table models). None of our data is stored in them."

## 3.2 Key methods: replace or add
| Method | Explanation |
|---|---|
| `loopPath(route, from, to)` | Walks the route's stops in loop order from `from` to `to`; each leg between two route stops is a `shortestPath` (Dijkstra) call; returns one `Route` with all stops and total km |
| `bookRide(...)` | Checks service hours, then the route rule, then the one-booking rule. It loops over active buses **whose route serves both stops**, measuring `loopPath` from each bus to the pickup, then applies the reassignment and capacity rules |
| `getDriverQueue(bus)` | Starting at the bus's stop, follows its route order: a stop with pickups or drop-offs is STOP, others are SKIP, and pickups the bus is too full for are SKIP_FULL |
| `serviceStatus()` / `fridayReminder()` | OPEN / PRAYER / CLOSED from day of week and time; the reminder text shown from Friday morning until 2:30 PM |
| `nextDeparture(route)` | First trip after the current time, skipping Friday-prayer trips; "Tomorrow/Monday 7:30 AM" after the last trip |

## 3.3 Exceptions: add a row
| `ServiceUnavailableException` | `bookRide()`: weekend, Friday 12:30–2:30 PM, before 7:30 AM or after 10:30 PM (unless demo mode) | `WebServer` (error reply → dialog "Service Unavailable"), `PassengerPanel.doBook()`, `ConsoleMenu` |

## 3.5 Frontend: new paragraph (OUTDATED parts: no Swing GUI and no admin screens any more; for the connection, use the 3.5 section at the top)
> **One website for every role.** `WebServer` uses the JDK's built-in `HttpsServer`, so no external library is needed.
> It serves a single responsive website (nothing to install; it is opened in the phone's or laptop's browser) and a JSON API that calls the same `TransitSystem` object as the
> Swing GUI. After login, the app shows passenger, driver or admin screens based on `getRole()`. The design is
> "Modern Transit": a live campus map (Leaflet + OpenStreetMap) fills the screen, with each official route drawn
> in its own colour, and panels slide up from the bottom. On a laptop the panel moves to the left and the map
> fills the right. A ☀️/🌙 button switches light and dark mode. Passengers get a ticket with an ETA countdown ring,
> the route timetable with the next departure highlighted, and the Friday prayer reminder. Drivers get the
> STOP/SKIP queue and can share GPS. Admins get KPIs, fleet cards with the CCTV slider, bookings, the report and
> the AI advisor. Every screen asks the server again every 2 seconds, the same as the Swing timer. Phones only allow
> GPS on HTTPS, so the server uses `keytool` to make a local certificate for the laptop's Wi-Fi address.

## 4. Screenshots: extra figures
| Figure | Caption |
|---|---|
| 16 | Login screen of the website on a phone |
| 17 | Booking sheet over the live map, showing which routes serve the trip |
| 18 | Ticket with ETA ring and "Reassigned: WXY 1234 is full" |
| 19 | Timetable with Friday prayer trips crossed out (`CLOCK=2026-12-04 12:05`) |
| 20 | Driver screen: route BA queue with SKIP stops |
| 21 | Admin screens: Live KPIs, Fleet with CCTV dialog (dark mode) |
| 22 | Laptop layout of the admin dashboard |

## 7. Conclusion: future improvements
Remove "Show bus positions on a campus map" (done). Add:
- "Support trips that need a change at UM Central in one booking."
- "Use GPS for live ETA along the road, not only for arrival."
- Keep "YOLO on a Raspberry Pi". ("Hash passwords" is done in 2.3.)

## 9. References: add
7. Department of Development and Estate Maintenance (JPPHB), Universiti Malaya. *UM Shuttle Bus routes AB, BA, C, D, 13, E and notes* (UM-WOW 2025/26 posters).
8. Leaflet 1.9.4. https://leafletjs.com/ · OpenStreetMap contributors, ODbL.
9. MDN Web Docs. Geolocation API; Progressive Web Apps.
