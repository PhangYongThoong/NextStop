# NextStop — Smart Demand-Responsive UM Campus Bus System

WIX1002 FOP project and ILMUCode Hackathon, G04, Track 2: Campus Life & Student Services (SDG 11, SDG 9).

**One website for passengers and drivers.** Both open the same website in a
browser; there is nothing to install. It shows different screens depending on who logs in. On a phone it
fills the screen like an app, and on a laptop it becomes a dashboard with the map on the right. The website is the program's GUI (the text menu was removed in 6.6).

| Who | What they see |
|---|---|
| Passenger | Live map, booking sheet (A and B with the next bus and its free seats), ticket with live ETA ring, Loop page, AI assistant, trip history |
| Driver | Live map of their route, STOP / SKIP queue, the bus moves by live GPS or simulation, **AI passenger camera**, start / end shift. Drivers also **run the fleet**: KPIs, demo mode and simulation switches, add a bus, all bookings, report, charts and the AI Dispatch Advisor |

**There is no separate admin / transport-office account (removed in 2.4).** Every driver can add buses and use the
fleet tools, but a driver can only **end the shift of, or remove, their own bus**. If a driver removes their bus,
the next bus they add becomes theirs.

**AI passenger camera (2.4).** On the Drive tab, *Start camera* uses the phone's camera and the COCO-SSD people-detection
model (TensorFlow.js) to count the people on the bus, draw a box around each person, and send the number to the Java
backend every few seconds (`TransitSystem.updateOccupancyFromCamera`). It replaces the manual CCTV slider.
The pictures are processed **on the phone and never uploaded**; only the number is sent. *Test with a photo* counts
the people in a chosen picture (useful for the demo). The model files are stored in `web/vendor`, so no outside website
is needed; the phone downloads about 20 MB from the laptop the first time. Counting is approximate (people hidden
behind others can be missed), so it is a prototype of an edge-AI camera. Like GPS, the camera needs the `https://` address.

Design: "Modern Transit", with the map full screen and panels sliding up from the bottom.
The ☀️/🌙 button switches between light and dark mode, and the app remembers the choice.

The backend follows the report: plain Java (JDK 17+), **arrays with counters and no Collections**,
pipe-delimited `.txt` files, custom exceptions, the `CampusUser` and `LoopBus` hierarchies, Dijkstra on a
`double[][]` distance matrix, and `AIHelper` with hand-written JSON. **No external Java libraries are used.**

### New in 7.7: buses never "fly" on the map
- **Steady pace:** every bus move on the map goes at one speed along the roads (1 km takes 8 s). Before, every move was
  squeezed into at most 13 s, so a long shortcut to or from API (4-6 km) raced across campus.
- **Simulation:** after a long leg the bus waits on the road until it would really have arrived before its next move
  (`TransitSystem.legMillis`, `LoopBus.busyUntil`). If a new move still comes early, the map finishes the current road first.
- **Missed updates:** if the map skipped a poll (phone screen off, app in the background, a failed request), it fills the
  gap with the shortest road path (`roadPath` in common.js) instead of a straight line.

### New in 7.6: route picker stays put
- **Driver map:** opening the *All routes* menu no longer moves the button; the menu opens under it, lined up on the right,
  and the A / B rows line up.

### New in 7.5: small fixes
- **My trips (passenger Profile):** the 3 latest trips, then a **▾ Show all N trips** button under the list; when open, all
  trips show and the button moves to the bottom as **▴ Show fewer** (before, the "Show all" title stayed in the middle).
- **Driver map:** the *All routes* picker sits in the top-right corner (the top bar is empty since 7.4).

### New in 7.4: simpler driver page, cleaner log-in, slower bus moves
- **Driver Profile tab** (4 tabs now: Drive · Camera · Dispatch · Profile; drivers no longer have the Loop tab, the stop
  queue already lists their stops): name, ID and plate; Language and Dark mode; **My bus** (plate, loop, Standard or
  Express, seats); **End shift**; Log out. The top of the driver page keeps only the route picker.
- **Simpler Drive card:** "No stops yet / Wait here for new bookings." in one place; one line for the load
  ("👥 6 / 30 on board · 0 booked") instead of the bus header and three boxes; **▶ Start shift** appears on the Drive card
  only when the driver is off duty; the "how to move the bus" hint is small grey text.
- **Log-in page:** no language or dark-mode buttons, and always light. The user's choice (Profile) comes back after log-in.
- **Slower bus moves on the map:** a bus drives at a steady map speed (about 1 km every 8 seconds, 3 to 13 seconds a move,
  gentle start and stop) instead of jumping in 2 seconds, so in simulation it is seen driving most of the 15-second step.

### New in 7.3: first-time guide, Profile tab, smoother bus moves
- **First-time guide (passengers):** after "No, I want to book a ride" (or at once if they already have a booking), a
  short tour dims the page and points at the real buttons one at a time: Pickup / Drop-off, Best bus, Book shuttle,
  Loop, Profile and ❓. *Skip / Back / Next*, English and BM. It shows once per account on that browser; the **❓** button
  at the top of the Ride map plays it again.
- **Profile tab** (was Trips): name, ID and matric number; **Settings** with Language (English | BM) and a Dark mode
  switch; the 3 latest trips (*Show all* for the rest); the recovery code; **Log out**. For passengers the top of the
  page now only has ❓, so the map has more room. Drivers keep the name, BM, 🌙 and log-out buttons at the top.
- **Buses follow the road on a shortcut.** Before, a bus taking a shortcut flew to the next stop in a straight line, and
  a bus arriving at a stop where another bus waited jumped straight into the "2 buses" bubble. Java now sends the stops
  of the road each bus just drove (`leg`), and the map moves the bus along those streets, then groups it.

### New in 7.2: map on the Loop page
- **Loop tab:** pressing **A** or **B** shows a map of that loop only (its line along the real roads, its stops with UM
  Central bigger, and the buses running on it now) above the list of stops. Tap a stop or bus on the map to see its name.

### New in 7.1: cleaner maps
- **Passenger map:** the *All routes / A / B* picker (top right) was removed. Passengers always see both loops as thin
  lines with their own trip drawn on top, so the map never gets messy. Drivers keep the picker.
- **Driver map:** never shows the 📍 pickup / drop-off pins (they are for passengers only). Before, pins from a passenger
  who logged out on the same browser could stay on the driver's map.

### New in 7.0: simpler for new users
- **Simpler ticket.** One big line says what to do now (*Be at KK12 by 10:41* / *On board. Getting off at KK8 / KK10
  (about 2 min)*), four steps show the progress (Booked → Bus coming → On board → Arrived), and the rest (status, booking
  ID, stop list, assistant, "different bus") is under **Details**. Alerts such as *Not your bus* sit at the top.
- **One recommended bus** on the booking sheet (bus, arrival time, wait and seats); the other choices are under *Other options*.
- **Plain words:** BOOKED, ON BOARD, DIDN'T COME, NO STOP, "Not sure they're on board" for the driver.
- **The stop list moves with the bus.** On board, the stops already passed fold into one line (*✓ Passed: UM Central*)
  and the bus's stop is marked *🚌 bus here*. With live GPS, driving within 50 m of a stop with nobody to pick up or drop off
  now counts as passing it (as in simulation), so the list, *stops away* and the ETA move on too.
- **Compare nearby stops was removed** (the ⚖️ button, `/api/passenger/compare`, `compareStops()` and the `StopOption`
  class), to keep the Ride page short.

### New in 6.9: unconfirmed riders on the driver card
- When the camera counts fewer people than booked and more riders than that did not check in, nobody can tell who is
  missing, so they become *unconfirmed* (6.3). The driver card now lists them in an **Unconfirmed riders** card:
  ❔ *Siti · from KK9 · gets off at KK3/KK4/KK7: asked before that stop*, ⏳ *Ahmad · asking now: getting off at UM
  Central? (24 s)*, ✓ *confirmed: on board to UM Central*, or ✗ *no answer: no-show, no stop at KK3/KK4/KK7* (shown for 2
  minutes). Before, the driver only saw how many were unconfirmed.

### New in 6.8: slower simulation
- In simulation mode a bus now moves **one stop every 15 seconds** (was 5), so a demo has time to show check-in, the
  camera check and the shortcut choice. The check-in questions and the "bus coming early" check still run every 5 seconds.

### New in 6.7: no waiting rule, no drive button
- **The driver never has to wait.** The 6.6 "leave as soon as everyone is on" box ("Waiting for Ahmad (150 m)…", "Leave
  without them?") and the "missed the bus" check were removed. The bus leaves when it is ready; a passenger who was not
  there is still found by the camera check (6.3). The "Be at the stop by" promise and "bus coming early" alert stay.
- **No "Drive to next required stop" button.** The bus moves by itself: in **simulation mode** (Dispatch → ⚙️ Demo
  settings → Simulation) every bus without live GPS moves to its next required stop every 15 seconds, and with **Live GPS**
  it arrives automatically within 50 m of the stop. The Next stop card says which one is on ("🤖 Simulation mode…" or
  "Turn on Live GPS or simulation mode to move the bus"), and the driver gets an "Arrived at …" message at each stop.

### New in 6.6: shortcuts that really save time, website only
Before, a shortcut could make the bus arrive before the students, so it either left them behind or waited, and the
shortcut saved nothing. Now:
- **Be at the stop by the earliest time.** At booking Java works out the earliest the bus can reach your pickup if the
  driver takes every shortcut it would be offered, and the ticket says **"Be at KK9 by 08:35. The bus usually arrives
  08:35–08:38."** A shortcut can't make the bus earlier than that, so it never arrives before you.
- **Bus coming early.** If the bus can now come at least a minute earlier than promised (a booking ahead was cancelled, or
  it is ahead of time), the promise moves earlier and your phone pops up **"🚌 Your bus is coming early: be at KK9 by
  08:33"** (vibration, sound and a phone notification if allowed).
- **Text menu removed.** `Main` starts the website directly (no start menu); `ConsoleMenu` was deleted (27 classes).

### New in 6.5: one website, one package
- **The Java Swing GUI was removed.** The website (HTML/CSS/JavaScript served by the Java `WebServer`) is the program's
  GUI, and it already had every feature (shortcut card with the green map preview, check-in, AI camera, wrong-bus switch…).
  The hackathon brief allows any frontend as long as all processing is in Java, which it is.
- **The `src/nextstop` package was removed** too: only the Swing driver window used it (for Member 2's shortcut map
  popup). The website shows the same shortcut advisory on the live map. Now there is one package, `smarttransit`, with no
  duplicate class names.
- **Start menu:** press Enter to start the website, 2 for the text menu (6.6 removed the menu: the website starts
  straight away). The run scripts compile only `src/smarttransit` and start from a clean `out/` folder.

### New in 6.4: shorter loop, arrival times, wrong bus
- **20-stop loop.** KTM Angkasapuri, Pantai Permai and Bangsar South are no longer NextStop stops: RapidKL T789 already
  runs between UM and Bangsar South / Pantai Hillpark, so NextStop serves the campus and the student homes in PJ. The lap is
  **13.9 km instead of 21.8 km** (a bus about every 21 min each way instead of 29). The Loop page tells students going off
  campus to take RapidKL. Old trips in the demo history that used those stops now use PASUM or Faculty of Engineering.
- **Truer times.** The time per stop is only counted for stops where the bus really stops (someone boards or gets off);
  empty stops are skipped and cost nothing. Over all 380 stop pairs the average trip (wait + ride) is now **18 min**
  (worst 36 min); it was 28 min (worst 62) before these two changes.
- **A vs B before booking.** Each loop shows when its bus comes *and when you arrive*, e.g.
  *A: next bus in 12 min · arrive in 21 min* / *B: a bus is at the stop now · arrive in 32 min*. The recommended one is
  green: *"wait 12 min more, arrive 11 min sooner"*. Rule (Java, used by booking too): take the bus that arrives first,
  but don't wait for it if a bus that comes sooner arrives less than **10 minutes** later.
- **Wrong bus.** While you wait, if another bus is at your pickup and yours is not, the ticket shows
  **"🚫 WXY 1234 is at KK5: not your bus"** with your bus's plate and ETA. Already on the wrong bus? Tap
  **🔄 I got on a different bus** and type that bus's code (each bus has its own code) or choose its plate. Java cancels the
  old booking (frees the seat) and books you on the bus you are on with the same drop-off, so it won't skip your stop. If
  changing at the next stop is at least 10 min faster, it offers *"I'll get off at KK9"*. Typing another bus's code at
  check-in is caught too: *"That code is for WVA 3456, not your bus. Did you get on WVA 3456?"*
- **Demo:** P01 books *KK5 → KK11* (the A/B lines show the recommendation; the ticket warns that WXY 1234 at KK5 is
  not your bus). Log in as D01 (WXY 1234) to see its bus code, then P01 taps *I got on a different bus* and types it.

### New in 6.3: check-in and camera no-show
- **Check-in:** when the bus is at the pickup, a passenger within 50 m of the stop is checked in automatically. Otherwise
  they tap **✅ I'm on the bus** (location must be near the stop, or, with no location, they type the **4-digit bus code**
  shown on the driver's screen, new at every stop). The driver sees each boarded passenger as ✓ or ⚠.
- **No-show only when the camera says so:** if the camera counts fewer people than booked, the ⚠ passengers get 30 s to
  answer "Are you on the bus?". Then the driver gets one button, **No-show these N**, when the numbers fit; otherwise the
  passengers become *unconfirmed* and are asked "Are you getting off at KK9?" before the bus stops there (no answer = no
  stop, and a shortcut can be offered after the check). If the camera count matches, nothing happens.
- **Demo:** P01 books *PASUM → KK1*; the driver drives until Ahmad boards; Ahmad taps *I'm on the bus* and types the bus
  code. For the no-show: P02 boards without checking in; on the Camera tab the driver takes a photo showing fewer
  people than are booked on board; wait 30 s, then tap *No-show these 1*.

### New in 6.1: "you are here" for every passenger
Passengers always see their location as a blue dot on the map (when the phone shares its location), with or
without a booking. The dotted walking route to the pickup is added as soon as a booking is CONFIRMED.

### New in 6.0 / 6.2: colours
Loop **A is blue, B is yellow** (dark "B" text so it stays readable), so red only ever means *drop-off* or *full
bus*. Your location is a **pink** dot; your own bus has a dark ring. The walking time label
now sits above the "you are here" dot so it never covers the pickup pin.

### New in 5.9: full bus sign, trip pins and walking route
- **Full bus (F):** when a bus is full (on board + booked seats = capacity), the driver's Drive tab shows a big red
  **"🚫 FULL · booked passengers only"** sign: the driver only lets on passengers who show a booking for that bus.
  Someone who still gets on can always register on board (never refused, as they are already on the bus).
- **📍 Pins:** the pickup (route colour) and drop-off (red) are marked on the map, both while choosing stops and on the ticket.
- **Walking route to the pickup:** while the booking is CONFIRMED, the website follows the phone's location (GPS) and
  shows a blue "you are here" dot and a **dotted walking line** to the pickup with *"🚶 5 min · 364 m"*, like a maps
  app; the ticket says *"5 min walk to PASUM (364 m)"*, or *"You're at PASUM"* within 40 m. The route is worked out in
  Java (`WalkRouter`, `/api/passenger/walk`): it asks the OpenStreetMap foot-routing service with `HttpURLConnection`
  and reads the reply with String methods; without internet it uses a straight line (+30%) and says it is an estimate.
  GPS needs the https address (or `localhost`, or the Tailscale Funnel link).

### New in 5.6: "Are you on a bus right now?"
Riders who got on without booking would be invisible: the bus could skip their stop or take a shortcut past it. So
each time a passenger opens the website **without an active booking**, it asks *"Are you on a bus right now?"*.
*Yes* → choose the bus (drop-down of buses in service, with the stop each is at) and where you get off (only stops
ahead, in driving order, worked out in Java). A booking is created straight away as **BOARDED**, so the stop becomes a
STOP in the driver's queue and no skip or shortcut misses it. *No* → the normal booking screen; the question comes back at the next log-in. There is also a
link *"Already on a bus without a booking?"* under Book shuttle, and text-menu option 7.
Java: `TransitSystem.dropoffChoices`, `registerOnBoard` (throws `DuplicateBookingException`, `InvalidInputException`,
`InvalidStopSelectionException`; never "bus full", because the passenger is already on the bus); endpoints `/api/passenger/onboard-stops`, `/api/passenger/onboard`.

### New in 5.5: Camera tab for drivers
The AI passenger camera (and its CCTV cross-check) moved from the Drive tab to its own **Camera** tab, so the driver's
tabs are Drive · Camera · Dispatch · Loop and the Drive tab stays short.

### New in 5.1 - 5.4: map
- Buses are small **bus icons** (stops stay round dots); tap one to show its label, tap again or the map to close.
  Your own bus is bigger with an orange ring and always on top.
- **Green shortcut preview (driver):** while a shortcut is offered, the live map shows the shortcut in **green** and the
  normal route as **grey dashes** (both paths come from Java, `TransitSystem.shortcutOffer`), the website version of Member 2's
  shortcut map popup, on the real street map.

### New in 5.0: CCTV cross-check and demand forecast (the overview's "AI analytics")
- **CCTV cross-check:** every camera count (phone AI camera, or the simulated CCTV in simulation mode, which uses Member
  3's `OccupancySensorSimulator`) is compared with the bus's boarding/alighting tally. If they differ by 3 or more people,
  the driver's camera card and the bus card on Dispatch show a warning, e.g. *"Camera counted 14, boarding tally is 6:
  8 more people than booked. Riders without a booking?"*. The check is written to the trip log and the report
  (`TransitSystem.cctvMismatch`, `cctvCheckText`).
- **Demand forecast:** Dispatch has a *Demand forecast* card built from the booking history: the peak hours (at least 1.5x
  the average and 3+ bookings), the busiest pickup stop in each, a recommendation ("start an extra bus towards KK12 15
  minutes before 8 AM"), a *PEAK SOON* warning in the hour before a peak, and *CROWDED NOW* for stops with 5+ waiting
  (`TransitSystem.bookingsByHour`, `peakHours`, `demandForecast`). The AI Dispatch Advisor and its offline tips use it,
  and it is printed in the report.
- `seed/bookings.txt` now holds two weeks of completed trips (73 bookings) so the forecast has history to work with.

### Put the website online for everyone (Tailscale Funnel)
The team shares the website with one public `https://` link made by **Tailscale Funnel**, for example
`https://nextstop.<tailnet>.ts.net/`. The program still runs on a team laptop; Funnel forwards visitors from the
internet to it with a real HTTPS certificate, so phones get GPS and the camera without installing our certificate.
1. Install **Tailscale** on the laptop (tailscale.com/download) and sign in.
2. One time, in the admin console (login.tailscale.com): **DNS** → enable **MagicDNS** and **HTTPS Certificates**.
   In **Access Controls**, Funnel must be allowed; the default policy already has
   `"nodeAttrs": [ { "target": ["*"], "attr": ["funnel"] } ]`.
   Optional: rename the machine to `nextstop` so the link starts with `nextstop.`.
3. Start NextStop as usual (`run-server.bat` / `./run-server.sh`).
4. In a second terminal run:
   `tailscale funnel --bg 8080`
   Use the plain HTTP port 8080, not 8443: Funnel adds HTTPS itself with a real Tailscale certificate, so visitors get
   no certificate warning, and because the link is `https://`, the phone's GPS and camera work. The command prints the
   public link (`https://<machine>.<tailnet>.ts.net`); visitors do not need the Tailscale app.
   - `tailscale serve status`: see what is being shared.
   - `tailscale funnel reset`: stop sharing.
- The link only works while that laptop is on, connected to Tailscale and running NextStop. Open it a few minutes
  before a demo. Traffic goes through Tailscale's relay servers: fine for a class demo, but turn it off afterwards.
- All data stays in `data/*.txt` on that laptop, so accounts, log-ins ("remember me" via `data/sessions.txt`) and
  bookings are kept between restarts.
- Optional, cloud hosting: the `Dockerfile` and "cloud mode" are still there. When a host sets the `PORT` environment
  variable, `WebServer` opens just that port with plain HTTP and reads settings such as `API_KEY` from environment
  variables. A cloud host must give the app a permanent disk, otherwise the txt files reset on every restart.

### New in 4.8: all processing in Java
- The website no longer works anything out itself. The A / B lines on the booking screen come from
  `/api/passenger/options` (`TransitSystem.tripOptions`: stops on the ride, next bus, free seats), and every path drawn on
  the map (each loop, the trip preview, the driver's queue) comes from Java with all stops on the way
  (`TransitSystem.roadPathThrough`, Dijkstra). The JavaScript Dijkstra and stop-counting were removed; the website only
  displays what Java sends (hackathon rule: "the frontend must use the Java backend for all processing").

### New in 4.7: team changes merged, and fixes (Swing and `src/nextstop` removed in 6.5)
- **Team additions kept:** the `src/nextstop` module (console app, `NextStopEngine`, `RoadNetwork`, the Google-Maps-style
  **shortcut map popup** in the Swing driver window), AI reason codes in `AIServiceException`, and the regenerated
  `web/road-geometry.json` with real road shapes.
- **Build scripts fixed:** `run`, `run-server` (.bat and .sh) now compile `src/nextstop` too. Before, they stopped with
  "package nextstop does not exist" (NetBeans was fine because Maven compiles the whole `src` folder).
- **Shortcut map popup fixed:** it now draws the shortcut `TransitSystem.shortcutOffer()` found, so the map always shows the
  stop and road the bus really drives to. Before, it worked out its own target in stop-list order and ignored passengers
  getting off, so it could point to the wrong stop, or not appear at all and silently answer "stay on route".
- **One AI log:** `AIHelper` no longer writes a second `ai_log.txt` in the project folder; every reply is logged once in
  `data/ai_log.txt` by `AIFeatures`.
- **Loop order changed** so no bus drives back the way it came: … KK12 → **KK1 → PASUM** → KTM → Pantai Permai → Bangsar
  South → **Engineering** → International House … In the overview order (Bangsar South → KK1) the shortest road from
  Bangsar South to KK1 went back through Pantai Permai, KTM and PASUM, so PASUM → KK1 took 8.6 km. Now no stop is passed
  twice in a lap (21.8 km instead of 21.3 km). **Update the stop list in the report to this order.**
- The ticket shows "pickup" only on the first stop and "drop-off" only on the last.

### New in 4.2 / 4.3: simpler names and screens
- The two loop directions are just **A** and **B**. Instead of "clockwise", the app says where the bus is heading:
  *"A · towards KK3 / KK4 / KK7"* on the booking screen, *"A · towards KTM Angkasapuri · at PASUM"* for drivers, and
  "A · towards KK3 / KK4 / KK7" on the Loop page and the map route picker.
- **Ride tab, cleaner on phones:** the *Live shuttles* list moved to the Loop tab (each loop lists its buses). The A / B
  lines show what matters for your trip: *"next bus in 4 min · 24 seats free · 3 stops"*. *Near me* and *Compare* are
  small buttons next to *Book shuttle*, so the panel is shorter and more of the map shows.
- **Laptop:** the panel is a floating card over the map, only as tall as its content (long panels scroll inside it).
- Dispatch shows only 3 KPIs (active buses, free seats, waiting). Trips, skipped stops, km, fuel and CO₂ are still in the
  report. Voice announcements are a small 🔇/🔊 button on the Next stop card, and the tab icons line up.

### New in 4.1: Dispatch tab and passenger time
- The driver's website now has **3 tabs: Drive, Dispatch, Loop**. *Dispatch* joins the old Fleet and Report tabs: KPIs,
  the buses on the loop, add / remove your own bus, charts, the AI Dispatch Advisor and the report. The **Bookings tab is
  gone**: a driver only sees the passengers of their own bus (on the Drive tab). Demo mode, Simulation and Shortcuts are
  folded away under **⚙️ Demo settings** at the bottom, because they are testing tools, not normal driver controls.
- **Passenger time card:** every bus keeps a driving clock (minutes driven plus time at each stop served). When a
  passenger boards, the wait since booking is recorded; at the drop-off, the ride time and the time the same ride would
  take stopping at every stop. Dispatch shows the averages next to a **fixed 30-minute timetable (15 min average wait)**.
  In a 400-tick simulation: average wait **about 6.5 min** with shortcuts (15–18 without, no better than a timetable) and average ride about 9 min instead of
  about 20 stopping everywhere (4.7 loop order, 3 runs). The numbers are saved in `stats.txt` and printed in the report.

### New in 4.0: NextStop campus loop
The project is now **NextStop**. The six JPPHB routes (AB, BA, C, D, 13, E) and their timetables are gone:
- **One loop, two directions** (23 stops in 4.0, 20 since 6.4). **A** (UM Central → KK3/4/7 → APM…) and **B** (UM Central → KK9 → KK13…) visit the same stops in opposite
  order: UM Central → KK3/4/7 → APM → KK8/10 → API → KK11 → KK5 → KK12 → KK1 → PASUM → KTM Angkasapuri →
  Pantai Permai → Bangsar South → Engineering → International House → Flat SS17 → SK Sri Damai → Happy Mansion → Gate A →
  Shell 17/22 → Seksyen 16 → KK13 → KK9 → back to UM Central (about 21.8 km per lap; 6.4 removed KTM, Pantai Permai
  and Bangsar South, 13.9 km).
- **6 buses**, 3 each way, circulating continuously 7:30 AM – 10:00 PM with no timetable (about one bus every
  29 minutes in each direction, less when empty stops are skipped). Two of them are **express** buses.
- **Booking picks the direction for you:** every bus with a free seat is checked, and the one that gets the passenger to
  the drop-off soonest (time to reach the pickup + ride) wins. No more changing buses at UM Central.
- **Loop page** (replaces Schedule): each direction's stops in order, the next bus at every stop, where the buses are,
  lap length and time between buses. Weekends and the Friday prayer pause (12:30–2:30 PM) still apply.
- **Compare nearby stops** (Ride → ⚖️ Compare stops): enter two stops, how many minutes you
  walk to each, and your destination. NextStop checks every bus with a free seat (a bus that passes before you can walk
  there is caught on its next lap) and shows which stop gets you there first.
- **Classes renamed to match the overview:** `CampusUser` (abstract) → `StudentUser`, `DriverUser`; `LoopBus` (abstract)
  → `StandardLoopBus`, `ExpressLoopBus`. Express buses are a little faster (24 vs 20 km/h), lose less time per stop
  and get shortcut advisories from 0.5 km instead of 1 km. New exceptions `InvalidStopSelectionException` (was
  `InvalidRouteException`) and `DataFileException` (a bad line in a data file is skipped with its file and line number).
- `buses.txt` has an 8th field, the bus type (`STANDARD` / `EXPRESS`); `routes.txt` is `code|name|stops` (no trips).

### New in 3.1: shortcut advisories
Buses follow their route and skip empty stops. When the shortest road (Dijkstra) to the next required stop saves at
least 1 km, the driver sees **⚡ Shortcut available** with *Take shortcut* / *Stay on route*. The stops it misses always
have nobody waiting and nobody getting off; a new booking at one of them cancels the shortcut. Turn it on or off with
*Shortcut advisories* under Dispatch → ⚙️ Demo settings. **The 31 extra shortcut roads in `seed/roads.txt` are estimates**: run the map
data tools (section 8) on a laptop with internet to replace them with real distances.

### New in 2.3
| Feature | Where |
|---|---|
| **Simulation mode**: buses drive their routes by themselves (one stop every 15 s) and simulated riders (P05–P10) book trips, so the map, tickets and fuel/CO₂ numbers come alive for the demo video | Driver → Dispatch → ⚙️ Demo settings → *Simulation* |
| **"Your bus is arriving" alert**: when the bus is 1 stop away the phone vibrates, chimes and shows a banner | Passenger ticket |
| **Password hashing**: passwords are stored as salted SHA-256 (`sha256$salt$hash`), using the JDK's `MessageDigest`. Old plain-text passwords are upgraded at the next login | `User.java`, `data/users.txt` |
| **Insights charts**: bookings per route, busiest pickup stops, bookings by hour | Driver → Dispatch |
| **Easier stop picking**: search box, recent stops, ⇅ swap, and tap a stop on the map | Passenger → Ride |
| **Bahasa Melayu / English** switch (BM/EN button), remembered on each device | Top bar and login page |
| **Trips with a change of bus** at UM Central, booked in one go | Passenger → Ride |
| **Map bubbles**: several buses at the same stop show as one "N buses" bubble (tap to list them); buses glide along the real roads when they move | Live map |
| **Stay logged in** after a server restart (only a SHA-256 hash of each login token is saved, in `data/sessions.txt`, for 7 days) | `WebServer.java` |

Server messages (error details, AI replies, trip log) stay in English; everything the website itself shows is translated.

---

## 1. The NextStop loop

| Loop | Stops (then round again) | Buses |
|---|---|---|
| A (UM Central towards KK3) | UM Central → KK3/KK4/KK7 → APM → KK8/KK10 → API → KK11 → KK5 → KK12 → KK1 → PASUM → Faculty of Engineering → International House → Flat SS17 → SK Sri Damai → PJ220 Happy Mansion → Gate A → PJ233 Shell 17/22 → Perumahan Seksyen 16 → KK13 → KK9 | WVA 3456, VAB 5678, VKN 9012 (express) |
| B (UM Central towards KK9) | the same stops in reverse order | WXY 1234, WPE 1313, WQE 2026 (express) |

The overview lists 22 stops; KK9 is kept between KK13 and UM Central, and KTM Angkasapuri, Pantai Permai and Bangsar
South are left to RapidKL (T789 runs between UM and Bangsar South / Pantai Hillpark), so the loop has 20 stops (13.9 km).

**How "demand-responsive" works on the loop:**
- Buses circulate all day but **only stop where someone is waiting or getting off**. The other stops are SKIP, and every
  skipped stop counts towards the fuel and CO₂ report. When a shortcut past empty stops saves enough distance, the
  driver gets a **shortcut advisory** (see 3.1).
- A booking goes to the bus that gets the passenger to the drop-off soonest, in either direction.
  If the nearest bus is full, the booking moves to the next one and the passenger sees "Reassigned: … is full".

**Service hours:**
- Buses circulate 7:30 AM – 10:00 PM, Monday to Friday.
- No service on weekends.
- No service during Friday prayer, 12:30 PM – 2:30 PM.

Outside those times, booking fails with `ServiceUnavailableException`. On Fridays the app shows a prayer
reminder from the morning.

**Demo mode.** The drivers' *Dispatch* tab (⚙️ Demo settings) has a switch that lets bookings through at any time, so you can
test and record the video at night or on a weekend. It starts **on**. Turn it off to show the real rules.
To film a specific time, such as Friday 12:45, add `CLOCK=2026-12-04 12:45` to `config.txt` and restart.
Remove that line afterwards.

Stop **coordinates are approximate**, placed only for drawing the map. Correct them in `seed/stops.txt`
(`id|name|latitude|longitude`), then run `reset-data`. Road distances are in `seed/roads.txt` (km).

## 2. Requirements

- **JDK 17 or later.** Check with `javac -version`. The JDK includes `keytool`, used for HTTPS.
- A laptop and phones on the **same Wi-Fi**. See the hotspot tip in section 4.
- Internet on the phones only for map tiles and the AI.

## 3. Start it

- **NetBeans:** File → Open Project → choose the `SmartTransitUM` folder. Press **F6**, then type `3` in Output.
  Or right-click the project → **Run Maven → Run web server**.
- **Windows:** double-click `run-server.bat`. **Mac / Linux:** `./run-server.sh`.

The server prints the addresses to use:
```
  Website (this laptop):        http://localhost:8080/
  Website (phones, same Wi-Fi): https://192.168.1.23:8443/
  Certificate for phones:      http://192.168.1.23:8080/cert
```
On the first run, Windows asks about the firewall. Allow Java on **Private networks**.
If it says *port already in use*, stop the other run (red ■ in NetBeans), or set `HTTP_PORT` / `HTTPS_PORT` in `config.txt`.

`run.bat` / `run.sh` (or `run-server.*`, which does the same) compiles and starts the website; open an address it prints.
Don't run two copies at once, because both write to the same `data/` files.

## 4. Open it on phones

1. Use the same Wi-Fi as the laptop, then open the `https://<laptop-ip>:8443` address.
2. At the "connection is not private" warning, tap **Advanced → Proceed** (Chrome)
   or **Show Details → visit this website** (Safari).
3. Log in. There is nothing to install; just keep the page open (a bookmark helps).
4. Drivers: turn on **Live GPS** in the Drive tab and allow location access.

> **Campus Wi-Fi tip:** university Wi-Fi often blocks phones from reaching a laptop. Use a phone **hotspot**
> for the laptop and the phones, then restart the server. It makes a new certificate for the new IP automatically.

**Optional, to remove the warning:** open `http://<laptop-ip>:8080/cert` on the phone
and install `smarttransit-ca.crt` as a **CA certificate**.
- **Android:** Settings → Security → More → Encryption & credentials → Install a certificate.
- **iPhone:** install the profile, then turn it on in Settings → General → About → Certificate Trust Settings.

## 5. AI (ILMU API)

Copy `config.example.txt` to `config.txt` and set `API_KEY=...`. Never commit `config.txt`.
Without a key, the assistant gives `[AI offline]` rule-based answers: the route to take, the next
departure, your booking, and service warnings. Every reply is logged in `data/ai_log.txt`.

## 6. Demo accounts and demo script

**Login page (2.5):** choose **Passenger** or **Driver** at the top. The account must match the chosen role
(a passenger ID on the Driver tab is refused with a hint). The dashed **Demo account** button under *Log in* shows the
demo ID and password for the chosen role (P01 / pass123 or D02 / drive123), and tapping it fills both fields in.
*Create an account* is only shown for passengers. The app remembers the last role chosen on each device.

**Driver page (3.0):** the top card shows the **next stop**, its distance and time, and who boards / gets off there
(first names). After arriving, a **Boarded here** card shows the bus code and who checked in (✓/⚠); no-shows come
from the camera check (see *New in 6.3*). **🔊 Voice announcements** (the small 🔇/🔊 button on the Next stop card) read
the next stop aloud in English or Bahasa Melayu. The full stop queue and the trip log fold away underneath.
**Demo:** P03 books *KK3/KK4/KK7 → UM Central*; with simulation on, D02's bus moves there by itself (Lim boards, shown with ⚠ until Lim checks in).

**Forgot password (2.9, passengers):** after signing up, the passenger sees a **recovery code** once
(e.g. `K7QM-2XPA-9RTD`, with a Copy button). On the login page, *Forgot password?* asks for the user ID, the recovery
code and a new password. After a reset the old code stops working and a new code is shown. Five wrong codes in a row
lock resets for that account for 10 minutes. Passengers who signed up before 2.9 can make a code under
*Trips → Recovery code*. Only a salted SHA-256 hash of the code is stored (6th field of the `PASSENGER` line in `users.txt`).
**Demo:** P01's recovery code is **`DEMO-RCVR-CODE`**. After you use it, P01 gets a new code, so run `reset-data` to get the demo code back.
Drivers don't sign up or reset passwords on the website.

| Role | ID / password | Notes |
|---|---|---|
| Passenger | P01 / pass123 (also P02–P04) | |
| Simulated riders | P05–P10 | used by simulation mode; matric number `SIMULATED` |
| Driver | D01 / drive123 | WXY 1234, bus B, starts at KK5 and **full** (39 on board + P02's reserved seat) |
| Driver | D02 / drive123 | VAB 5678, bus A |
| Driver | D03–D06 / drive123 | VKN 9012 (A, express), WVA 3456 (A), WPE 1313 (B), WQE 2026 (B, express) |

1. **Reassignment:** P01 books **KK5 → KK11**. WXY 1234 is at KK5 but full, so the booking goes to
   **WQE 2026** (D06, express) with "Reassigned: WXY 1234 is full".
2. **Driver queue and shortcut:** D06 sees SKIP for the empty stops, STOP KK5, then STOP KK11, and a
   **⚡ Shortcut available** box. Press *Take shortcut* or *Stay on route*, then switch on simulation (Dispatch → ⚙️ Demo settings) and the bus drives there itself.
   The passenger's ticket changes to BOARDED, then the trip completes.
3. **Simple ticket:** P02 books KK12 → Flat SS17. The ticket shows one big line (*Be at KK12 by …*), the four steps
   (Booked → Bus coming → On board → Arrived) and hides the details under *Details*.
4. **Simulation:** Driver → Dispatch → ⚙️ Demo settings → switch on *Simulation* and watch the buses move. After a minute the
   **Passenger time** card compares the average wait with a fixed 30-minute timetable (15 min).
5. **AI camera:** D02 → Drive → *Test with a photo* (a picture of a group) or *Start camera* and point it at your team:
   the people are boxed and counted, and the bus's "on board" number updates for everyone.
6. **Exceptions:** D02 tries to remove another driver's bus, or a bus with bookings (InvalidInput); book twice
   (DuplicateBooking); same pickup and dropoff (InvalidStopSelection); book when every bus is full (BusFull);
   turn demo mode off on a weekend (ServiceUnavailable); remove the API key (AI fallback).
7. **Loop page and Friday prayer:** Loop tab; for the prayer screens use `CLOCK=2026-12-04 12:05` (reminder)
   or `12:45` (break).
8. **Report:** Driver → Dispatch → *Generate & save* writes `data/route_report.txt`.

`reset-data.bat` / `reset-data.sh` puts the demo data back (stop the program first).

## 7. Project layout

```
src/smarttransit/   26 Java classes (17 core + 8 exceptions + WebServer), one package
web/                the website: index.html, app.js, common.js, i18n.js (EN/BM labels), style.css, icon
                    (sw.js only clears the offline cache left by the earlier installable version)
web/vendor/leaflet  Leaflet 1.9.4 map library (BSD-2), browser-side only
web/vendor/tfjs, web/vendor/coco-ssd   TensorFlow.js 4.22 and the COCO-SSD model (Apache-2.0), browser-side only
data/               live data: stops, roads, routes, users, buses, bookings, stats, ai_log, route_report
seed/               starting copy of the data, used by reset-data
cert/               created on first run (local HTTPS certificate). Do not commit.
config.txt          your API key and optional settings. Do not commit.
pom.xml, nbactions.xml   NetBeans / Maven project files
```

`routes.txt` format: `code|name|S01,S02,...|07:30@S01,08:00@S01,...` (stop loop, then each trip's time and starting stop).
`buses.txt` gained a 7th field, the route code: `B01|WXY 1234|40|39|ACTIVE|S01|AB`.
`bookings.txt` gained a 10th field, the connecting trip's booking ID (empty if none), and the status `WAITING`.
`users.txt` stores passwords as `sha256$salt$hash`. `stats.txt` also stores `SIMULATION=0/1`.

## 8. Map data tools (team-made)

The stop positions and road data come from real map data. To redo them:

1. **Stop positions:** start the server and open `http://localhost:8080/picker.html`. Tap a stop in the list, click its exact
   spot on the map, then press *Copy all stops.txt lines* and paste the result into `seed/stops.txt` and `data/stops.txt`.
2. **Road distances and shapes** (needs internet; uses the public OSRM router), from the project folder:
   ```
   javac -d tools/out tools/*.java
   java -cp tools/out RoadDistanceTool     (updates data/roads.txt, keeps roads.txt.bak)
   java -cp tools/out RoadGeometryTool     (writes web/road-geometry.json, so route lines follow real streets)
   ```
   Then copy `data/roads.txt` to `seed/roads.txt`, so `reset-data` keeps the new distances.

The tools are not part of the app; like the app, they use only plain arrays.

## 9. Team Git scripts (Windows)

- `git-pull.bat`: get teammates' latest changes. Run it **before** you start editing.
- `git-push.bat`: commit and push your changes with a short description. Run `reset-data.bat` first if you only
  tested bookings, so test data is not uploaded.

## 10. Troubleshooting

| Problem | Fix |
|---|---|
| Phone cannot open the page | Same Wi-Fi? Allow Java through the firewall. Try a phone hotspot. |
| "Port … is already in use" | Stop the other run, or change the ports in `config.txt`. |
| Booking says "No shuttle service…" | Outside service hours, so turn on demo mode (Driver → Dispatch → ⚙️ Demo settings). |
| Camera says "needs HTTPS" | Use the `https://…:8443` address on the phone. |
| GPS says "needs HTTPS" | Use the `https://…:8443` address. |
| Map is grey | No internet on the phone for map tiles. Everything else works. |
| Start the demo again | Stop the program, then run `reset-data`. |
