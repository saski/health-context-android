# Health Context Android

`health-context-android` is the Android companion for the Health Context
system. Its primary job is to turn Health Connect history into one useful
morning coaching message: what yesterday and the recent trend mean, and what
action is worth taking today. Detailed records remain available as supporting
evidence. It is not a medical app or a cloud sync service.

The companion repository,
[`health-context-pipeline`](https://github.com/saski/health-context-pipeline),
defines the cross-platform tracking outcome, the history format, and
the path by which an explicitly enabled summary can be used in ChatGPT Health.

## What the app reads

After you grant the corresponding Health Connect permissions, the app groups
today's or yesterday's information into six compact domains:

- daily activity: steps, active and total calories, distance, elevation,
  floors and cadence;
- workouts: reconciled exercise sessions plus available speed, power and
  cycling cadence summaries;
- sleep: every session and its duration;
- body: weight, body fat, water, bone and lean mass, height and basal metabolism;
- nutrition: distinct food entries, populated nutrient totals and hydration;
- indicators: heart rate, resting heart rate, HRV, oxygen saturation,
  respiratory rate, VO2 max, blood pressure, blood glucose and temperature.

It reports a domain as available, partial, unavailable, or requiring
permission. No record is treated as zero, and a missing manual nutrition entry
remains an explicit gap rather than an error.

## Reading the dashboard

The dashboard leads with the latest daily review: one supported conclusion, a
short longitudinal interpretation, one suggested action and one optional
readiness check-in. Daily domains stay collapsed under **View supporting data**.
Each domain card shows up
to three observed metrics with their measured value and, when useful, their
time or interval. Open **View details** to see the remaining observations,
named gaps, and missing permissions.

An observed domain can also open its source app. If one installed source is
available, the app launches it; if several sources contributed, Android shows
a chooser. This opens the source app at its normal launcher entry point unless
that app provides a stable public deep link. The app does not guess private
vendor screens.

Daily automation is summarized as **Ready**, **Needs attention**, or
**Paused**. Its controls, folder selection, permissions, and manual recovery
actions remain collapsed under **Configure** during normal use. A missing
optional health observation is a data gap, not an automation failure.

Color communicates data state, not health quality:

- green means a value was observed;
- amber means the domain mixes observed metrics and gaps;
- gray means no record was available for the selected day;
- red means user action, normally a missing permission, is required;
- blue is reserved for controls and domain identity.

An unavailable value is never displayed as zero and does not imply inactivity,
poor sleep, or another medical conclusion.

### Avoiding duplicate activity

More than one app can write the same walk or workout to Health Connect. The
app treats only a near-identical overlap of the same exercise type from two
different apps as one session. It preserves the chosen source and identifies
the excluded duplicate source. Concurrent workouts of a different type and
merely adjacent sessions remain separate.

For consistent daily totals, make Zepp/Amazfit the priority source once in the
Health Connect app's data-management or app-priority settings for activity.
Leave Google Fit and the phone enabled if they add data Zepp does not produce;
the app's reconciliation protects the workout list, while Health Connect's own
priority controls its aggregated activity totals. The companion app never
deletes or changes any Health Connect record.

## Privacy boundary

The app reads Health Connect in the foreground when opened. If you explicitly
enable daily synchronization, it also requests background-read access for the
same summary domains and exports the previous day in a flexible morning
window. It requests full history access when the installed provider supports
it so existing trends can be backfilled later. It has no Internet permission,
does not write Health Connect records, and does not read exercise routes or
location. It writes only inside the folder selected through Android's system
picker; it has no OAuth credentials or broad Drive access.

## Use it

1. Open the repository in Android Studio and run the `app` configuration on an
   Android device with Health Connect available.
2. Open **Mi salud**.
3. Tap **Conceder permisos** and approve the listed read permissions. The first
   update after this coverage expansion asks for more categories once.
4. The app refreshes when opened; **Actualizar** remains available as recovery.
5. Open **Configure**, tap **Choose folder**, and choose the
   `Health context` folder in Google Drive. Android will remember only that
   folder until you change it.
6. Tap **Enable export** and grant Health Connect background-read access.
   The app immediately attempts yesterday's export and schedules a daily run
   in the morning. Android may defer the exact execution time.
7. Use **Export the selected day now** only as a manual
   recovery path.
8. Wait for Google Drive to show the file, then start a conversation in the
   ChatGPT Health project. The app reports a local write only; it does not
   claim that the project has already read the file.

## Health history in Drive

`health-context-history.md` is a Markdown table with one row per local calendar
date, newest first. Exporting a date again updates its row without adding a
duplicate. A final row takes precedence over a provisional row for the same
date. A final date can still have gaps in individual measurements.

The table includes the coach's conclusion, interpretation and recommendation
when available. Each blood pressure reading keeps its systolic and diastolic
values together in mmHg and includes its recorded time when available.
Multiple readings can appear in the same row. The table distinguishes a
missing measurement from a missing Health Connect permission.

Migration from the older dated files and latest copy keeps the originals
recoverable. Verify the migrated history and its recoverable originals in
Drive before relying on the new history. Keep daily synchronization paused
during migration.

## Morning health coach

The optional morning review turns the previous day and recent history into a
small, local coaching loop. Enable it once after the Health context folder and
background read access are configured. On Android 13 or later, also approve
notifications.

Around 09:00 local time, WorkManager reads the previous day, writes its
**final** row in the history, stores the review locally, and posts a low-priority
notification. Android may delay the exact time. Opening the notification shows:

- one supported conclusion instead of a raw metric dump;
- a brief interpretation of yesterday's activity, training, sleep, recovery
  and recorded nutrition in the context of the last 7/28 days;
- one recommendation for today, such as keeping the plan, reducing intensity,
  choosing yoga/mobility or a walk, or prioritizing recovery;
- one contextual **Good**, **Loaded**, or **Unwell** check-in that recalculates
  the recommendation locally and is stored only on the phone;
- one quiet confidence note when missing data materially limits the judgement;
- `useful` / `not useful` feedback stored only on the phone.

The review is deterministic: it uses no cloud AI, network service or diagnosis.
It can reason about direction and consistency only when enough comparable days
exist. Food advice remains qualitative unless personal goals and adequate
recording coverage exist. Workout count and duration use reconciled
exercise-session records and Health Connect's priority-aware duration when
available; isolated speed, cadence, or power cannot create a workout. A recorded
feeling is subjective context, never a clinical measurement.

**Update review** runs the same previous-day path for initial verification or
recovery; it is not intended as a daily requirement. If Android missed
scheduled work, the next run fills missing rows within the previous seven days
and always finalizes yesterday without duplicating dates. Pausing
daily synchronization also pauses the morning review because export and advice
share one trustworthy data path.

The practical success criterion is simple: does the morning message save manual
interpretation, and does its single recommendation improve today's decision?

An unavailable domain can simply mean that the relevant device was not worn,
has not synchronized, or that no manual entry was made. It is not a diagnosis.

## Development and synchronization

Android Studio is the primary build, test and device-install environment. Google
AI Studio remains optional for experiments and must synchronize through this
repository's `main` branch instead of acting as a separate source of truth.

See [DEVELOPMENT.md](DEVELOPMENT.md) for the verified local commands, USB setup
and the one-time migration note for builds previously installed by AI Studio.

## Status

The expanded Health Connect read path has been exercised on a physical device
with all supported permissions granted. Activity, Fit exercise sessions, Zepp
body measurements and manual nutrition entries have appeared in the app.
Foreground export and automatic previous-day export have both been validated
with the earlier per-day format. ChatGPT Health has read that format with
provenance and explicit gaps intact. Validation of the consolidated history in
Drive and ChatGPT Health is tracked separately in the pipeline's OpenSpec.
