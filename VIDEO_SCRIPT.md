# NextStop: video narration script (about 6:55, limit 5–7 min)

Follows section 6 "Video requirements" of the FOP project template. Checklist at the end.
Slides: the "NextStop: the bus comes to you" deck (15 slides: slide 4 is split into 4a and 4b; each slide's speaker
notes hold the same lines).

**One slide, one speaker. Voice first, then the screen.** We record in different places, so the voice and the screen
are recorded separately:
1. Each member records only their **voice** for their slides (a phone voice memo is fine), one file per slide, named by
   slide number and speaker (for example `04a_M4.m4a`), and sends it to the screen recorder.
2. **One screen recorder** (phone for the app, laptop running the server) records every demo and code shot. For each
   slide they open the demo cue player, load that slide's voice file, mark the actions once, start the phone's screen
   recording and press Start: after a 3-2-1 count-in the voice plays and the player shows what to tap and when, so the
   screen follows the real voice.
3. In editing, line up each voice file with its screen clip (both start right after the count-in), then put the clips in
   order of the file names and the video is done.

**Speakers = who built it** (team split from the NextStop overview; change names and roles to match your team):
- **Member 1**: backend core and data: arrays and counters, FileManager, text files, Dispatch report.
- **Member 2**: OOP and routing: CampusUser / LoopBus classes, booking, ETA, stop-skipping, shortcuts.
- **Member 3**: AI and analytics: AIHelper, AI assistant, AI Dispatch Advisor, camera / CCTV check, demand forecast.
- **Member 4**: GUI and connection: the website, WebServer, error messages, video editing.

| Slide | Part | Speaker | Time | Clip |
|---|---|---|---|---|
| 1 | Introduction | Member 1 | 0:00 – 0:20 | `01_M1` |
| 2 | The problem | Member 1 | 0:20 – 0:45 | `02_M1` |
| 3 | The idea | Member 3 | 0:45 – 1:10 | `03_M3` |
| 4a | Live demo, booking a ride | Member 4 | 1:10 – 2:00 | `04a_M4` |
| 4b | Live demo, on the bus | Member 3 | 2:00 – 2:45 | `04b_M3` |
| 5 | Live demo, driver | Member 2 | 2:45 – 3:40 | `05_M2` |
| 6 | Live demo, AI passenger camera | Member 3 | 3:40 – 4:10 | `06_M3` |
| 7 | Live demo, Dispatch and fleet | Member 1 | 4:10 – 4:35 | `07_M1` |
| 8 | Code: classes and inheritance | Member 2 | 4:35 – 4:55 | `08_M2` |
| 9 | Code: arrays, counters and files | Member 1 | 4:55 – 5:15 | `09_M1` |
| 10 | Implementation: business rules and AI | Member 3 | 5:15 – 5:40 | `10_M3` |
| 11 | How the frontend connects to Java | Member 4 | 5:40 – 6:05 | `11_M4` |
| 12 | Results: output files and reload | Member 1 | 6:05 – 6:20 | `12_M1` |
| 13 | Error handling: 8 custom exceptions | Member 4 | 6:20 – 6:45 | `13_M4` |
| 14 | Closing | Member 4 | 6:45 – 6:55 | `14_M4` |

Speaking time: Member 1 1:38, Member 2 1:08, Member 3 1:53, Member 4 1:38; about 6:18 of speech in total, 6:55 with the
slide holds.

Lines in *italics* are what to show; the rest is what to say (about 140 words a minute). Demo shots without speech
can be sped up 2× in editing so the video ends under 7 minutes. Start every clip on its slide for a second or two,
then switch to the demo or the code.

---

## Before recording
1. On the laptop that hosts NextStop: run `reset-data.bat` (or `.sh`), start NextStop and `tailscale funnel --bg 8080`.
   Open the Tailscale link (`https://nextstop.tail7dcbd7.ts.net/`) on the **phone** and the **laptop**: any network
   works, there is no certificate warning, and GPS and the camera work. The data lives on the hosting laptop, so
   reset it there.
2. Driver → Dispatch → ⚙️ Demo settings: **Demo mode ON** (so booking works at any time). Leave **Simulation OFF** until the demo says so.
3. Use a **fresh browser** (or clear site data) on the phone so the first-time guide shows.
4. Accounts: passengers **P01** (Ahmad), **P02**, **P03** and **P04** / `pass123`; drivers **D01** (WXY 1234, full, waiting at
   KK5) and **D06** (WQE 2026) / `drive123`. The demo starts at **KK5**: the walking route on the ticket starts from where
   the phone is, so record near KK5 or expect a longer route.
5. Record in slide order if you can: slide 4a makes P01's booking, and slides 4b, 5, 6 and 12 use it again.
6. Record slide 13 (error handling) last: it needs a restart with changed files, then `reset-data` again.

---

## Slide 1 · Introduction (0:00 – 0:20) · Member 1
*Title slide. Show each member's name on screen while it is said.*
> **Member 1:** Hi! We are group CODECRAFTERS, and this is NextStop, our project for Track 2, Campus Life and Student
> Services. We are [Name] on the backend and data files, [Name] on classes and routing, [Name] on AI and analytics,
> and [Name] on the website.

## Slide 2 · The problem (0:20 – 0:45) · Member 1
> **Member 1:** Today's UM shuttle app shows where the bus is, but its ETA is just the timetable: a bus every
> 30 minutes, so students wait about 15 minutes. The bus doesn't know who is waiting, so it can arrive full, and it
> drives the whole route even when it's empty. At peak hours, students end up late for class.

## Slide 3 · The idea (0:45 – 1:10) · Member 3
> **Member 3:** NextStop runs one loop through 20 UM stops in two directions, loop A and loop B, with three buses each.
> Students book a ride, and the bus only stops where someone gets on or off. When the stops ahead are empty, the driver
> gets a shortcut, so the bus is faster and uses less fuel.

---

## Slide 4a · Live demo, booking a ride (1:10 – 2:00) · Member 4
*Slide 4a, then the phone: log-in page (Create an account, Forgot password?), log in as P01, the first-time guide,
pick KK5 → KK11 with the A vs B comparison, tap Book ("Reassigned: WXY 1234 is full"), then the ticket.*
> **Member 4:** NextStop is one website for passengers and drivers, with nothing to install. A new student creates an
> account and gets a recovery code in case they forget the password, and passwords are saved as a salted SHA-256 hash,
> never as plain text. *(log in as P01; guide)* The first time, a short guide explains the app. I'm at KK5 going to KK11, so NextStop compares loop A and loop B and
> recommends the faster one. *(tap Book)* The nearest bus is full, so Java gives my seat to the next best bus; a bus
> is never overbooked. *(ticket)* My ticket tells me when to be at the stop, shows four progress steps, and draws the
> walking route to the pickup from OpenStreetMap.

## Slide 4b · Live demo, on the bus (2:00 – 2:45) · Member 3
*Slide 4b, then P01's ticket ("WXY 1234 is at KK5: not your bus"); laptop D01 shows WXY 1234's bus code; on the
phone tap "I got on a different bus" and type it. Then P03 (no booking): "Are you on a bus right now?"; the Loop
tab and the AI tab ("Where is my bus?").*
> **Member 3:** This bus is at my stop, but it's not mine, so the ticket warns me. If I get on the wrong bus anyway, I
> type the 4-digit code shown on that bus, and NextStop moves my booking to it with the same drop-off.
> *(P03, no booking)* If I'm already on a bus without a booking, I just choose where I get off, so the driver never
> skips my stop. *(Loop tab)* The Loop tab shows the next bus at every stop. *(AI tab)* The AI assistant knows the live fleet and my booking, so
> "Where is my bus?" gets a real answer.

## Slide 5 · Live demo, driver (2:45 – 3:40) · Member 2
*Slide 5, then the phones: D01 with the red "FULL · booked passengers only" sign; P04 books KK5 → KK11 (it goes to
WQE 2026), then D06's Drive tab: STOP KK5, the shortcut box (tap 🔊; then Dispatch → Demo settings → Simulation ON);
P02 checks in at KK5; laptop: Dispatch → AI Dispatch Advisor.*
> **Member 2:** *(D01)* This bus is full, so the driver sees a FULL sign and only lets on booked passengers. Anyone who
> gets on anyway registers on board, so the count stays right. *(D06)* The queue shows STOP only where someone gets on
> or off, and SKIP for the rest. When the stops ahead are empty, a shortcut appears with the
> time it saves.
> *(P02 check-in)* Within 50 metres of the stop, a passenger is checked in automatically by location. Tapping
> "I'm on the bus" far from the stop is refused, and without location the passenger types the 4-digit code on the
> driver's screen, which changes at every stop. *(Dispatch)* The AI Dispatch Advisor reads the fleet and the demand
> forecast and suggests where buses are needed.

## Slide 6 · Live demo, AI passenger camera (3:40 – 4:10) · Member 3
*Laptop or phone: Camera tab → Test with a photo (a picture of a group), or Start camera pointed at the team. Then the
no-show: P02 boarded without checking in; take a photo showing fewer people than booked; wait 30 s; tap "No-show these 1".*
> **Member 3:** Drivers can't count everyone by hand, so the Camera tab uses AI to box and count every person. If it
> sees 3 people but no one booked, the driver is warned: 3 riders without a booking. If it counts fewer than booked,
> the missing passengers get 30 seconds to answer "Are you on the bus?", then their seats are freed.

## Slide 7 · Live demo, Dispatch and fleet (4:10 – 4:35) · Member 1
*Laptop, any driver: Dispatch tab (KPIs, charts, passenger time card), then ⚙️ Demo settings and Generate & save.*
> **Member 1:** Any driver can open Dispatch: the KPIs, bookings per route and per hour, and a demand forecast. Every
> bus measures the real waiting time: about 6 and a half minutes, against 15 with a fixed timetable. Every skipped stop
> counts as fuel and CO₂ saved. Generate & save writes the report to route_report.txt.

## Slide 8 · Code: classes and inheritance (4:35 – 4:55) · Member 2
*Show CampusUser.java, StudentUser.java, LoopBus.java, ExpressLoopBus.java.*
> **Member 2:** TransitSystem holds all the rules. We have two inheritance hierarchies: CampusUser, with StudentUser
> and DriverUser, and LoopBus, with StandardLoopBus and ExpressLoopBus, which override the speed, the stop time and the
> shortcuts. So the same code works for every bus type: that's polymorphism.

## Slide 9 · Code: arrays, counters and files (4:55 – 5:15) · Member 1
*Show the arrays and counters in TransitSystem (e.g. `buses[]` and `busCount`), then FileManager and a `.txt` file.*
> **Member 1:** We don't use ArrayList. Every list is a plain array with its own counter, like buses and busCount, and
> the routes array doubles in size when it's full. FileManager saves everything to text files, one record per line,
> and loads them back when the program starts.

## Slide 10 · Implementation: business rules and AI (5:15 – 5:40) · Member 3
*Show `bookRide()`; then AIHelper.java and data/ai_log.txt.*
> **Member 3:** bookRide checks the service hours, the stops, one booking per student and free seats, then picks the
> bus with Dijkstra's shortest path. AIHelper calls the AI with HttpURLConnection and reads the JSON reply by hand.
> Every answer is logged in ai_log.txt, and if the AI is offline, a rule-based answer is shown.

## Slide 11 · How the frontend connects to Java (5:40 – 6:05) · Member 4
> **Member 4:** The website never makes decisions. JavaScript sends each request to our WebServer, built on the JDK's
> HTTP server, which calls TransitSystem. Java decides, saves the files and answers in JSON, and the page refreshes
> every two seconds. With Tailscale Funnel, the same program is shared online through one secure https link.

## Slide 12 · Results: output files and reload (6:05 – 6:20) · Member 1
*Show data/bookings.txt with the new booking line and data/route_report.txt. Stop the program, start it again,
refresh the phone: the ticket is still there.*
> **Member 1:** Here is our booking, saved in bookings.txt, and the report file we just created. Now I restart the
> program: the bookings, buses and users all load back from the files.

## Slide 13 · Error handling: all 8 custom exceptions (6:20 – 6:45) · Member 4
*Quick cuts, each showing the error dialog. Set-up: see "How to trigger" below.*
> **Member 4:** Our own exceptions are caught in WebServer and shown as messages. Wrong password:
> **AuthenticationException**. Same pickup and drop-off: **InvalidStopSelectionException**. Booking twice:
> **DuplicateBookingException**. Wrong bus code: **InvalidInputException**. A Saturday:
> **ServiceUnavailableException**. Every bus full: **BusFullException**. A broken data line: **DataFileException**.
> And with no AI key, **AIServiceException**, with an offline answer.

## Slide 14 · Closing (6:45 – 6:55) · Member 4
> **Member 4:** NextStop: shorter waits, smarter trips and no wasted stops. The bus comes to you. Thank you!

---

## How to trigger each exception (slide 13)

| Exception | How to show it in the app |
|---|---|
| AuthenticationException | Log in with a wrong password. |
| InvalidStopSelectionException | Choose the same stop for pickup and drop-off and tap Book. |
| DuplicateBookingException | The Book button is hidden once you have a ticket, so in the laptop browser press F12 → Console and run `Api.call('/api/passenger/book', {pickup:'S01', dropoff:'S05'})` while P01 has a ticket. Say: "the page hides the button, but Java still checks it." |
| InvalidInputException | "I got on a different bus" → type a wrong code such as `0000` ("No bus shows this code"). |
| ServiceUnavailableException | Stop the program. In config.txt add `CLOCK=2026-12-05 10:00` (a Saturday). Start again, turn Demo mode OFF, tap Book. |
| BusFullException | In the same restart: in data/buses.txt set the 4th number (on board) equal to the 3rd (capacity) on every line. Turn Demo mode ON, tap Book: "All active shuttles are at 100% capacity". |
| DataFileException | In the same restart: add a line `BROKEN LINE` at the end of data/bookings.txt. The console shows "Warning: skipped bookings.txt line …" when it starts. |
| AIServiceException | In the same restart: put `#` in front of the API_KEY line in config.txt. Ask the AI assistant a question: it answers with the offline fallback. |

After slide 13: stop the program, remove `CLOCK` and the `#` from config.txt, and run `reset-data` again.

---

## Checklist against the template (section 6)
- [x] Introduction: group members, chosen track, project and its purpose (slides 1–3).
- [x] Code explanation: main classes, inheritance, arrays and counters instead of ArrayList, custom exceptions, file I/O (slides 8, 9, 13).
- [x] Implementation: key methods, business rules, the AI feature, frontend ↔ Java connection (slides 10, 11).
- [x] Live demonstration: the GUI and every main feature (slides 4a–7).
- [x] Results: output files created, data reloads after a restart (slide 12).
- [x] Error handling: invalid input on purpose, each custom exception caught (slide 13).
- [x] Contribution: every member presents their own slides, one speaker per slide.
- [x] Length 5–7 minutes: about 6:55 with the slide holds; speed up the silent demo shots (2×) to stay under 7 minutes.

## Placeholders to fill in
- The four [Name]s on slide 1, in the order Member 1 – 4.
- The camera screenshot on slide 6 (Camera tab with boxes around people).
- Change the speaker roles if your team split the work differently.
