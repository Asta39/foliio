# Reading motivation: what Apple does, and what fits Folio

December 2026. How Apple Books and other Apple apps use goals, progress and feedback to bring people back, kept apart into what Apple documents, what others have observed, and what is our own reading. Then a recommendation for Folio.

Labels:
- **Documented**: Apple says so in its support guides, Human Interface Guidelines (HIG), newsroom or WWDC.
- **Reported**: observed in the apps by reputable press or reviewers; Apple doesn't document it.
- **Inferred**: our interpretation of Apple's intent.

Sources were gathered in one research pass; links are listed at the end.

## What Folio had before this work

The Home **Reading Goals** card showed:
- a ring for today's minutes against a daily target (5 minutes to start);
- the current streak and this week's seven days;
- books finished this year against a yearly goal (3 to start), with a slot for each book.

The defaults match Apple Books.

## Apple Books

**Documented**
- **Purpose.** Reading Goals arrived in iOS 13 (2019), presented as a way to make reading a daily habit.
- **Daily goal.** Minutes read per day, 5 by default, changed with an Adjust Goal control.
- **Streak.** Counts consecutive days on which the daily goal was met. A **record streak** is kept and shown alongside the current one, and you're notified when you set a new record.
- **Yearly goal.** Three books by default. Finished books and audiobooks fill a "Books Read This Year" row, with empty squares for the books still to go. Books can be marked finished by hand.
- **PDFs.** Left out of reading time unless an **Include PDFs** switch is on (added in iOS 13.1).
- **Notifications.** Two separate switches: **Coaching** (encouragement and nudges) and **Goal Completion** (reaching a goal or setting a streak record).
- **Sharing.** A goal notification can be opened to share the achievement with friends.
- **Turning it off.** Settings can turn Reading Goals off, which removes the indicators from Home and stops the notifications. A separate action clears all reading-goal data.
- **Placement.** In iOS 13 to 15 the goals lived under Reading Now; now they're on Home, behind a goals button.

**Reported**
- **Range.** The daily goal goes from 1 minute up to a full day.
- **Where time counts.** Only time spent inside Books counts. Reviewers say audiobooks count toward both goals; Apple confirms only the yearly one.
- **iOS 17.5.** Added a goal counter at the top of Home and a new goals icon.
- **Not found.** No source shows confetti, badges, leaderboards, a Reading Goals widget, or a year-in-review in Books. Their absence is unverified, not confirmed.

## Other Apple apps

**Documented**
- **Fitness (Activity rings).**
  - Three rings with daily goals, plus awards for personal records, streaks, milestones and monthly challenges, and limited-edition awards (for example, closing all rings seven days in a row in January).
  - A weekly summary every Monday suggests next week's goals.
  - **Trends** compares the last 90 days with the last year and gives specific coaching.
  - **Daily Coaching** can be switched off.
  - Competitions are opt-in, last seven days, and run between friends.
- **watchOS 11 made the rings forgiving.**
  - Goals can differ by day of the week.
  - Rings can be **paused** for a day, a week, a month or longer (up to 90 days) without losing award streaks. Apple's reasons: rest days, injury, or simply needing a day off.
  - **Change for Today** adjusts just one day's goal.
- **Journal.**
  - A writing streak counted in days *or weeks*, an Insights view, and an optional notification shortly before a streak ends.
  - Scheduled reminders, and a widget that can show the streak.
- **Screen Time.** A weekly report, delivered as one notification.
- **Health.** Highlights and Trends on the Summary tab, with optional trend alerts.
- **Apple Music Replay.**
  - Monthly and yearly highlights, an all-time view, and a shareable highlight reel of the year.
- **Photos Memories.** Generated automatically, with controls to feature a person, place or day less, or to turn Memories off.
- **Game Center** (games only).
  - Achievements are locked, in progress, hidden or completed, and in-progress ones show encouraging progress messages.
  - Challenges are framed as a contest of skill, not of time spent playing.

**Reported**
- Reviewers described the watchOS 11 pause as fixing "streak anxiety": one missed day used to wipe out a long streak, and some people gave up the habit altogether.

## Apple's design rules that apply

**Documented (HIG)**
- **Activity rings.** They are reserved for Move, Exercise and Stand. Other apps mustn't copy them or reuse them for other purposes, and their own rings should look clearly different.
- **Notifications.**
  - Don't send several for the same thing.
  - Avoid notifications that just tell people to do something in the app.
  - Use the app-icon badge only for unread notifications.
  - Never send marketing without explicit opt-in.
  - Give people in-app notification settings.
- **Feedback.** Match how loud the feedback is to how much the moment matters. Show status passively where it can be seen when needed, and confirm completion only for significant actions.
- **Widgets.** Glanceable, timely content tied to the app's main purpose.

## Patterns across Apple's apps

- **Small default goals** that you then adjust (Documented).
- **A streak plus a record,** so a broken streak still leaves something earned (Documented).
- **Forgiveness built in:** pausing, goals by weekday, weekly streaks (Documented). Apple appears to treat losing a streak as a reason people quit, and answered with flexibility rather than by removing streaks (Inferred).
- **Every nudge can be switched off,** often split into *coaching* and *completion*, with an overall off switch and a reset (Documented).
- **Regular look-backs:** weekly, monthly, yearly (Documented).
- **Social features are opt-in, between friends,** with no public leaderboards in Apple's non-game apps (Documented; absence Inferred).
- **Collectible badges appear in Fitness and games,** not in Books, Journal or Screen Time (Inferred from what was found).
- **Feedback stays quiet:** passive status, celebration kept for real milestones (Documented in the HIG).

## Recommendation for Folio

Folio's tone is calm, and the reader's attention belongs to the book. So the motivation should sit at the edges: on Home, at the end of a book, once a week. Never in the middle of a page. In order of value for effort:

1. **Record streak.**
   - Add "Best: 12 days" under the current streak.
   - When a record is broken, say so once, quietly.
   - *Basis: Books documents both the record and the notification.*
2. **Forgiving streaks.**
   - A **Rest Day** action on the goals card: today doesn't count against the streak, and the day's dot shows a small moon. Allow it up to a couple of times a week.
   - Later, **Pause Goals** for a holiday or illness.
   - *Basis: documented in watchOS 11 and Journal; reported fix for streak anxiety. This is where Folio can be kinder than Books.*
3. **One celebration that matters: finishing a book.**
   - When a book is finished, show a sheet with the cover, "Book 2 of 3 this year", that book's slot filling in, and Share.
   - Hitting the daily goal while reading gets only a small, brief note at the top of the page and a light haptic. No confetti.
   - *Basis: the HIG says to confirm only significant moments; Books shares achievements; Books' confetti is unverified.*
4. **Two notification switches, both opt-in.**
   - **Goal Completion:** records and the yearly goal.
   - **Coaching:** at most one gentle evening reminder, and only when there's a streak to keep and today's goal isn't met yet.
   - No app-icon badges. Ask for notification permission only when someone turns a switch on.
   - *Basis: Books' two switches; HIG notification rules.*
5. **"Your Week in Reading,"** shown on Home on Mondays.
   - Minutes, days read, pages, and books finished, compared with your usual week.
   - Through December and the first week of January it becomes a **Year in Reading** with a shareable card.
   - *Basis: documented weekly reports and Replay.*
6. **Goals settings.**
   - Turn Reading Goals off (hides the card), Count Audiobook Listening, Include PDFs, and Clear Reading Goals Data.
   - *Basis: Books documents each of these switches.*
7. **A goals widget.**
   - Today's ring, the streak and the week's dots, next to the existing Continue Reading widget.
   - *Basis: Journal's streak widget; HIG on widgets.*

**What to leave out:**
- **Badge grids, points or XP:** collectibles feel like a game, and Apple keeps them to Fitness and games (Inferred).
- **Leaderboards or public ranks:** Apple's only competitions are opt-in, between friends, and in Fitness.
- **Loss-framed copy** ("Don't lose your streak!"): this is the anxiety watchOS 11 moved away from (Reported).
- **More than one nudge a day, or badges on the app icon:** both are against the HIG.
- **Three concentric rings, or a ring styled like Activity's:** the HIG reserves those.
  - Folio's goal is a single ring in Folio's own orange. Keep it single and keep it Folio's colour.

**A further idea (Inferred, untested):** **milestones as moments rather than badges.** The first finished book, 10 books, the first 100 hours. These would show once, as a line in a reading history, and never in a trophy case. They reward without asking to be collected.

## Built in Folio (December 2026)

All seven recommendations are in the app now. Each one, and where to find it:

| Recommendation | What Folio does | Where |
|---|---|---|
| 1. Record streak | The goals card shows "Best: 12 days" under the current streak, or "Your longest yet". The day you pass an earlier record of 3 days or more, the reader shows "New record: 8 days in a row" once. A first streak growing day by day is never called a record. | Home → Reading Goals; the reader |
| 2. Forgiving streaks | **Take a Rest Day**: today won't break the streak, up to 2 a week, with Undo. **Pause Goals** for 1 week, 2 weeks, 1 month or 3 months, with Resume. Rest and paused days carry a streak over without adding to it; the week strip marks them with a small dot. | Tap the goals card → Days Off |
| 3. One celebration | **You finished**: the cover, the title, the year's spines with the new one filling in, "Book 2 of 3 this year", Share and Done. It waits until the book is closed, so it never covers the last page. Meeting the daily goal while reading gets a small note at the top of the page for four seconds and a light haptic. No confetti. | After finishing a book; the reader |
| 4. Two notification switches | **Goal Completion** (daily goal, record, the year's goal) only when Folio is closed, since the note covers it when it's open. **Coaching**: one reminder at 7:30 pm, only when there's a streak to carry on, today's goal isn't met, and today isn't a rest day or paused. Both are off until switched on. Android asks for notification permission only then. Each has its own channel, and neither shows a badge. | Settings → Notifications |
| 5. Look-backs | **Your Week in Reading** on Mondays: minutes, days read and books finished, next to your usual week (the 4 weeks before). A quieter week is described kindly, never scolded. **Your Year in Reading** from December 1 to January 7: hours, books, days, best streak, covers and (once there's more than one month to compare) the top month, with **Share Your Year**, which makes a 4:5 picture. Either can be hidden with ✕. | Home, under the goals card |
| 6. Goal settings | **Reading Goals** on/off (off hides the card and the widget's goals and stops goal notifications), **Count Audiobook Listening**, **Include PDFs**, **Clear Reading Goals Data**. | Settings → Reading Goals |
| 7. Goals widget | A 2×2 widget with today's ring and minutes, the streak, and the week's dots, matching Home. It's redrawn when reading time changes and every 30 minutes. | Home screen → widgets → Folio |

Listening now counts. Audiobook time is recorded as it plays, much as a reading sitting is (saved on pause, and every 10 minutes of a long listen). A recording played through its last chapter counts as a finished book, as Apple Books counts finished audiobooks.

Where Folio chose differently from Apple Books, and why:
- **Include PDFs is on by default.** In Folio a PDF is usually a book someone imported, not a document. Books' default is off.
- **Clear Reading Goals Data keeps recommendations.** Goals start again from that moment, but reading history isn't deleted. **Clear Reading History** (Settings → Privacy) deletes everything.
- **The record moment needs an earlier run of 3 days or more.** Otherwise every day of a first streak would be "a new record".

Not built: **milestones as moments** (the further idea above) and sharing a streak. Both would fit later without changing what's here.

## Other settings added with this work

- **Reading:** Page Turns (Curl, Slide, Scroll), Tap Either Side to Turn Forward, Volume Buttons Turn Pages, Keep Screen On, Show Time and Battery, Show Time Left in Chapter.
  - Time left comes from your own pace in each book: small forward page turns, measured once a few have been made.
  - Volume buttons are left to the volume while an audiobook or Read Aloud is playing.
- **Read Aloud:** Speed, and **Voice**: the phone's text-to-speech voices for each language, grouped by region ("Voice 1, 2…", as engines give voices only code names). Tapping one plays a sample. Voices not yet downloaded are listed per region with Download, which opens the engine's own download screen (Android doesn't let apps download voices).
- **Audiobooks and Storage:** Download on Wi-Fi Only (the download dialog starts with it), the size of downloaded audiobooks with Remove All Downloads, and the cover cache with Clear Cover Cache.
- **Privacy:** Reset Recommendations (moved from Home's ⋯ menu) and Clear Reading History.
- **Reset Preferences** now resets all of the above too. Streaks, rest days and pauses are history, not preferences, so it leaves them.

## Sources

Apple Books
- https://www.apple.com/newsroom/2019/09/oprahs-book-club-starts-a-new-chapter-with-apple/
- https://support.apple.com/guide/iphone/set-reading-goals-iph6013e96f4/ios
- https://support.apple.com/en-euro/guide/iphone/iph6013e96f4/13.0/ios
- https://support.apple.com/guide/books/ibks7c41beea/mac
- https://www.apple.com/apple-books/
- https://iphonelife.com/content/reading-goals-books-app (reported)
- https://ios.gadgethacks.com/how-to/become-better-reader-using-apple-books-reading-goals-0235619 (reported)
- https://9to5mac.com/2024/04/30/ios-17-5-new-features-release-date-and-more-details/ (reported)

Fitness and watchOS
- https://support.apple.com/guide/watch/track-daily-activity-apd3bf6d85a6/watchos
- https://support.apple.com/en-bw/guide/watch/apd29b30023c/watchos
- https://support.apple.com/guide/watch/apd68a69f5c7
- https://www.apple.com/newsroom/2024/06/watchos-11-brings-powerful-health-and-fitness-insights/
- https://9to5mac.com/2024/07/16/close-your-ringsbut-in-watchos-11-its-okay-if-you-dont/ (reported)

Other apps
- https://support.apple.com/guide/journal/dev19b1e375f/mac
- https://support.apple.com/en-kg/guide/iphone/view-your-screen-time-summary-iph24dcd4fb8/15.0/ios
- https://support.apple.com/guide/iphone/view-your-health-data-iphe3d379c32/15.0
- https://www.apple.com/newsroom/2025/06/introducing-the-apple-games-app-a-personalized-home-for-games/
- https://developer.apple.com/videos/play/wwdc2025/214/

Human Interface Guidelines
- https://developer.apple.com/design/human-interface-guidelines/activity-rings
- https://developer.apple.com/design/human-interface-guidelines/game-center
- https://developer.apple.com/design/human-interface-guidelines/notifications
- https://developer.apple.com/design/human-interface-guidelines/managing-notifications
- https://developer.apple.com/design/human-interface-guidelines/feedback
- https://developer.apple.com/design/human-interface-guidelines/widgets
