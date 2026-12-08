# NextStop — Smart Demand-Responsive UM Campus Bus System

WIX1002 FOP project and ILMUCode Hackathon, G04, Track 2: Campus Life & Student Services (SDG 11, SDG 9).

**One website for passengers and drivers.** Both open the same website in a
browser; there is nothing to install. It shows different screens depending on who logs in. On a phone it
fills the screen like an app, and on a laptop it becomes a dashboard with the map on the right. The Java Swing GUI and the Scanner text menu from the report still work.

| Who | What they see |
|---|---|
| Passenger | Live map, booking sheet (A and B with the next bus and its free seats), **Compare nearby stops**, ticket with live ETA ring, Loop page, AI assistant, trip history |
| Driver | Live map of their route, STOP / SKIP queue, "Drive to next required stop", live GPS, **AI passenger camera**, start / end shift. Drivers also **run the fleet**: KPIs, demo mode and simulation switches, add a bus, all bookings, report, charts and the AI Dispatch Advisor |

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
pipe-delimited `.txt` files, custom exceptions, the `User` and `DashboardPanel` hierarchies, Dijkstra on a
`double[][]` distance matrix, and `AIHelper` with hand-written JSON. **No external Java libraries are used.**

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
  **"🚫 WXY 1234 is at UM Central: not your bus"** with your bus's plate and ETA. Already on the wrong bus? Tap
  **🔄 I got on a different bus** and type that bus's code (each bus has its own code) or choose its plate. Java cancels the
  old booking (frees the seat) and books you on the bus you are on with the same drop-off, so it won't skip your stop. If
  changing at the next stop is at least 10 min faster, it offers *"I'll get off at KK9"*. Typing another bus's code at
  check-in is caught too: *"That code is for WVA 3456, not your bus. Did you get on WVA 3456?"*
- **Demo:** P01 books *UM Central → KK11* (the A/B lines show the recommendation; the ticket warns that WXY 1234 at UM
  Central is not your bus). Log in as D04 (WVA 3456) to see its bus code, then P01 taps *I got on a different bus* and types it.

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
  GPS needs the https address (or `localhost`, or the Render/tunnel link).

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
  normal route as **grey dashes** (both paths come from Java, `TransitSystem.shortcutOffer`), like Member 2's Swing
  map popup but on the real street map.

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

### New in 4.9: put the website online for everyone (Render)
`Dockerfile` + "cloud mode": when the host sets the `PORT` environment variable, `WebServer` opens just that port with
plain HTTP (the host adds HTTPS, so phones need no certificate), and settings such as `API_KEY` can come from environment
variables instead of `config.txt`. On your laptop nothing changes. Steps:
1. Upload this version to GitHub (the `Dockerfile` must be in the top folder of the repo).
2. Go to **render.com** → *Get Started* → sign up with **GitHub**.
3. **New + → Web Service** → pick your NextStop repo (allow Render to see it if asked; private repos are fine).
4. Render finds the Dockerfile. Choose a name (it becomes `https://<name>.onrender.com`), region **Singapore**,
   instance type **Free**.
5. Under **Environment Variables** add `API_KEY` = your ILMU key (optional: `BASE_URL`, `MODEL`). Never put the key on GitHub.
6. Click **Deploy Web Service**. The first build takes a few minutes; when the log says
   "NextStop web server is running in cloud mode", open the link on any phone or laptop.
- Free plan: the site sleeps after a while with no visitors; the first visit then takes about a minute. Open it a few
  minutes before a demo. Bookings made online reset to the demo data when the service restarts or redeploys.
- Every push to GitHub redeploys automatically. Times use Malaysia time (`-Duser.timezone=Asia/Kuala_Lumpur`).

### New in 4.8: all processing in Java
- The website no longer works anything out itself. The A / B lines on the booking screen come from
  `/api/passenger/options` (`TransitSystem.tripOptions`: stops on the ride, next bus, free seats), and every path drawn on
  the map (each loop, the trip preview, the driver's queue) comes from Java with all stops on the way
  (`TransitSystem.roadPathThrough`, Dijkstra). The JavaScript Dijkstra and stop-counting were removed; the website only
  displays what Java sends (hackathon rule: "the frontend must use the Java backend for all processing").

### New in 4.7: team changes merged, and fixes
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
- **Compare nearby stops** (Ride → ⚖️ Compare stops, Swing, text menu option 6): enter two stops, how many minutes you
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
| **Simulation mode**: buses drive their routes by themselves every 5 s and simulated riders (P05–P10) book trips, so the map, tickets and fuel/CO₂ numbers come alive for the demo video | Driver → Dispatch → ⚙️ Demo settings → *Simulation* |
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
| A (UM Central towards KK3) | UM Central → KK3/KK4/KK7 → APM → KK8/KK10 → API → KK11 → KK5 → KK12 → KK1 → PASUM → Faculty of Engineering → International House → Flat SS17 → SK Sri Damai → PJ220 Happy Mansion → Gate A → PJ233 Shell 17/22 → Perumahan Seksyen 16 → KK13 → KK9 | WXY 1234, VAB 5678, VKN 9012 (express) |
| B (UM Central towards KK9) | the same stops in reverse order | WVA 3456, WPE 1313, WQE 2026 (express) |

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

`run.bat` shows the report's start menu: 1 Swing GUI, 2 text menu, 3 web server, 4 web server + GUI.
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
**Demo:** P03 books *KK3/KK4/KK7 → UM Central*; D02 presses *Drive to next required stop* (Lim boards, shown with ⚠ until Lim checks in).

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
| Driver | D01 / drive123 | WXY 1234, bus A, starts **full** (39 on board + 1 reserved) |
| Driver | D02 / drive123 | VAB 5678, bus A |
| Driver | D03–D06 / drive123 | VKN 9012 (A, express), WVA 3456 and WPE 1313 (B), WQE 2026 (B, express) |

1. **Reassignment:** P01 books **UM Central → KK8 / KK10**. WXY 1234 is at UM Central but full, so the booking goes to
   **VKN 9012** (D03, express) with "Reassigned: WXY 1234 is full".
2. **Driver queue and shortcut:** D03 sees SKIP for the empty stops, STOP UM Central, then STOP KK8/KK10, and a
   **⚡ Shortcut available** box. Press *Take shortcut* or *Stay on route*, then *Drive to next required stop* twice.
   The passenger's ticket changes to BOARDED, then the trip completes.
3. **Compare nearby stops:** P02 → Ride → *⚖️ Compare stops*: KK12 (4 min walk) vs PASUM (6 min walk) to Flat
   SS17. The best stop is marked; *Book from this stop* sets it as the pickup.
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
src/smarttransit/   32 Java classes (17 core + 8 exceptions + 6 Swing + WebServer)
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
