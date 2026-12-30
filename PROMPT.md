# Snoring & Breathing Detection Android App Specification

Build an Android application in Kotlin and Jetpack Compose that detects **snoring** and **breathing** in real time using the **YAMNet** audio classification model integrated via the **TensorFlow Lite Audio Task Library**.

---

## 1. Core Audio Classification Requirements

- **Model & Library**: Integrate **YAMNet** (`yamnet.tflite`) using the **TensorFlow Lite Audio Task Library** (`org.tensorflow:tensorflow-lite-task-audio`).
- **Monitoring Control**: Provide a primary **"Start Monitoring"** button that starts live microphone audio classification (and toggles to **"Stop Monitoring"** while active). Handle required runtime permissions (`RECORD_AUDIO` and `POST_NOTIFICATIONS` on Android 13+) gracefully.
- **Live Classification Display**:
  - Whenever any sound is detected and recognized by YAMNet, display the classification name in real time (e.g., Snoring, Breathing, Speech, Singing, Crying, etc.) along with its confidence score and live sound level percentage.
  - If the detected sound cannot be classified by the model (e.g., no class exceeds YAMNet's base recognition score), display the label **`Unknown sound`**.

---

## 2. Target Sounds, Threshold Sliders & Validation Rules

- **Target Sounds (`Snoring` and `Breathing`)**:
  - Monitor both **`Snoring`** and **`Breathing`** from YAMNet's sound ontology and treat them identically.
  - Every valid `Snoring` or `Breathing` event contributes equally toward the same combined consecutive trigger count.
- **Consecutive Count Slider**:
  - Integer slider labeled **Consecutive Snores** with a **default value of `2`** and a **maximum value of `5`** (range `1` to `5`).
  - Sets the exact total number of consecutive qualifying `Snoring` and/or `Breathing` events required to trigger an alert.
- **Detection Window Slider**:
  - Integer slider labeled **Detection Window** with a **default value of `10` seconds** and a **maximum value of `30` seconds** (range `1` to `30` seconds).
  - Sets the rolling time window in which the consecutive qualifying events must occur.
- **Confidence Threshold Slider**:
  - Slider ranging from **`70%` to `100%`** in **`1%` increments**, with a **default value of `80%`**.
  - Applies identically to both `Snoring` and `Breathing`.
- **Sound Level Threshold Slider**:
  - Slider ranging from **`1%` to `100%`** in **`1%` increments**, with a **default value of `50%`**, where `1%` maps to the lowest measurable sound level and `100%` maps to the maximum sound level the microphone signal can reach.
  - Measure the **average sound level strictly during each detected snoring or breathing period**, excluding quiet periods between snores or breaths.
  - A `Snoring` or `Breathing` event is only valid when **both** its YAMNet confidence meets or exceeds the Confidence Threshold **and** its average sound level during that detected period meets or exceeds the Sound Level Threshold.
- **Alert Notifications Toggle Switch**:
  - Provide a toggle switch (**enabled by default**) to enable or disable alert notifications.
  - When **enabled**, the looping alert sound, looping vibration, status bar notification, and full-screen Alert Screen are generated as usual when the trigger count is reached.
  - When **disabled**, no alert sound, vibration, full-screen Alert Screen, or status bar notification is generated; however, `Snoring` and `Breathing` detection, consecutive counting, Detection Window audio recording, cooldown, and logging continue working as usual so snores can be logged silently without disturbing the person while sleeping.
- **Alert Volume Slider (Independent App Volume)**:
  - Slider on a scale of **`1` to `100`** in steps of **`1`** (default **`80`**), where `1` is the quietest and `100` is the loudest.
  - Operates **independently of Android's global Alarm volume setting** so that setting the app's Alert Volume to `100` plays at the true maximum loudness the device can produce even if Android's global Alarm slider is set lower.
  - Does not leave global device volume settings altered: while an alert is actively playing, the app temporarily and silently maximizes alarm stream headroom, scales playback solely through the app's 1–100 gain control, and immediately restores the user's exact original global Alarm volume when the alert stops.
- **Exact Consecutive Counting & Reset Behavior**:
  - The number of distinct qualifying events required to trigger an alert **must exactly match the slider setting** (e.g., if set to `2`, exactly 2 distinct qualifying events trigger the alert; if set to `3`, exactly 3 distinct qualifying events trigger the alert).
  - Deduplicate overlapping YAMNet inference frames from a single continuous sound so one physical snore or breath spanning multiple inference buffers is evaluated and counted exactly once.
  - Only trigger when **every** consecutive `Snoring` or `Breathing` event in the sequence meets both the confidence threshold and the average sound level threshold within the rolling Detection Window.
  - If a distinct `Snoring` or `Breathing` event falls below either threshold, or if a non-target active sound interrupts the sequence, immediately **reset the consecutive counter to `0`**.
  - Expire previously counted events once they fall outside the rolling Detection Window.
- **Post-Alert Cooldown**:
  - After the alert is dismissed (or after the trigger count is reached in silent mode), **wait 10 seconds** before resuming detection and counting the next sequence.

---

## 3. Full-Screen Alert Screen, Looping Alerts, Status Bar Notification & Window Audio Recording

Whenever the configured number of consecutive qualifying `Snoring` and/or `Breathing` events is detected within the Detection Window:

1. **Save the Detection Window Audio (Always)**: Maintain a rolling microphone audio buffer during monitoring and export the audio sampled over the duration set by the **Detection Window** slider to a local WAV audio file (captured before starting any alert sound).

When the **Alert Notifications** toggle switch is **enabled**, also perform all of the following alert actions (skipping all of them when the toggle is disabled):

2. **Play Alert Sound in a Continuous Loop**: Play the alert sound continuously in a loop at the independent full-range loudness set by the **Alert Volume** slider (`1`–`100`), temporarily maximizing alarm stream headroom during playback and restoring the device's original global Alarm volume immediately on stop.
3. **Vibrate in a Continuous Loop**: Vibrate the phone continuously in a loop until dismissed.
4. **Send a Single Status Bar Notification**: Generate a single high-priority Android status bar notification per alert (sent **once**, never resent during the sound/vibration loop) that overwrites/deletes any previous alert notification using a single constant notification ID so notifications never accumulate.
5. **Display the Full-Screen Alert Screen**:
   - Display a dedicated full-screen **Alert Screen** showing the text **"Snore Detected"** and beneath it a large **"Stop Alert"** button.
   - When the Alert Screen is initially displayed, **turn the device's screen on** (even if the device is in sleep mode or locked) and **keep the screen on** until the Alert Screen is dismissed.
   - Pause audio classification while the Alert Screen and looping alarm sound are active.
   - Keep the alert sound and vibration looping until the **"Stop Alert"** button is pressed.
   - When **"Stop Alert"** is pressed:
     - Immediately stop the looping alert sound and looping vibration, and restore the device's original global Alarm volume.
     - Delete/cancel the alert notification from Android's status bar.
     - Dismiss the Alert Screen and release keep-screen-on / wake flags so the display turns back off when returning from sleep.
     - Begin the 10-second cooldown before resuming snore/breathing detection.

---

## 4. Background Execution & Wake Lock

- When **"Start Monitoring"** begins, keep the phone alive and continue monitoring **even when the screen is turned off**.
- **The device must not sleep while monitoring**: run the audio pipeline inside a foreground service (`foregroundServiceType="microphone"`) and hold a `PowerManager.PARTIAL_WAKE_LOCK` for the duration of monitoring.
- Release the wake lock and stop the foreground service cleanly when monitoring stops.

---

## 5. Unlimited Persistent Detection Log, Date/Time Display, Audio Playback, CSV Export & Clear Controls

- **Filtered Detection Log with Date, Time & Average Sound Level**:
  - List **only qualifying `Snoring` and `Breathing` events**, appending an entry only when a distinct qualifying event is detected (do not log ambient sounds or update every second).
  - Store **both the date and time** when each snore or breathing event occurred. Display the short ISO date (e.g., `2026-12-30`) **directly to the left of the time** (e.g., `2026-12-30 03:15:22`) on every log row, along with YAMNet confidence and the **measured average sound level** during that detected snore/breathing period.
- **Unlimited Retention & Exact Counters**:
  - Retain **all** logged items (and their recorded WAV clips) indefinitely until manually deleted, and display **every** retained item in the log list without truncating older entries.
  - Ensure the **Snores** and **Alerts** counters displayed in the log pane always match the exact number of items and triggered alerts in the list.
- **Enable/Disable Logging Toggle**:
  - Provide a button to enable or disable logging (**enabled by default**).
  - When disabled, new detections are not appended to the log while live classification, alerts, and audio clip capture continue operating normally.
- **Inline Recorded Audio Playback**:
  - In the log panel, directly above each sound entry that reached the consecutive trigger count, display a **Play** button to play back the saved Detection Window audio file.
  - While the audio is playing, the button switches to **Stop** (allowing manual stop). When playback completes naturally, the button must automatically revert back to **Play**.
- **Durable Local Persistence**:
  - Persist all log entries (including date, time, and measured average sound levels), counters, and saved audio clip references to local storage so that log history and playable clips are automatically reloaded into the log panel after the app is force-stopped and restarted.
- **Export Log to CSV (`snoring-log.csv`)**:
  - Provide an **Export CSV** button on the log panel that exports all retained log data in standard CSV format with a header row to a file named **`snoring-log.csv`** in Android's **`Download`** folder (using zero-permission `MediaStore.Downloads` on Android 10+), **overwriting** the file if it already exists.
  - Combine the date and time into a single **`date_time`** column (`yyyy-MM-dd HH:mm:ss`) and include the measured **`average_sound_level_percent`** column for every snore/breathing event alongside **`sound`**, **`confidence_percent`**, **`alert_triggered`**, and **`audio_clip`**.
- **Complete Clear Action**:
  - Provide a **Clear** button on the log panel that stops any active clip playback, clears the displayed log and counters, and permanently deletes all stored log data and recorded audio files from disk.

---

## 6. "Sounds" Modal Dialog

- Provide a button labeled **"Sounds"**.
- When clicked, open a **modal dialog** displaying the complete list of all 521 YAMNet sound classes below, rendered **without leading dashes** (with `Snoring` and `Breathing` highlighted as active alert triggers):

```text
A capella
Accelerating, revving, vroom
Accordion
Acoustic guitar
Afrobeat
Air brake
Air conditioning
Air horn, truck horn
Aircraft
Aircraft engine
Alarm
Alarm clock
Ambient music
Ambulance (siren)
Angry music
Animal
Applause
Arrow
Artillery fire
Babbling
Baby cry, infant cry
Baby laughter
Background music
Bagpipes
Bang
Banjo
Bark
Basketball bounce
Bass drum
Bass guitar
Bathtub (filling or washing)
Beatboxing
Bee, wasp, etc.
Beep, bleep
Bell
Bellow
Belly laugh
Bicycle
Bicycle bell
Bird
Bird flight, flapping wings
Bird vocalization, bird call, bird song
Biting
Bleat
Blender
Bluegrass
Blues
Boat, Water vehicle
Boiling
Boing
Boom
Bouncing
Bow-wow
Bowed string instrument
Brass instrument
Breaking
Breathing
Burping, eructation
Burst, pop
Bus
Busy signal
Buzz
Buzzer
Cacophony
Camera
Canidae, dogs, wolves
Cap gun
Car
Car alarm
Car passing by
Carnatic music
Cash register
Cat
Caterwaul
Cattle, bovinae
Caw
Cello
Chainsaw
Change ringing (campanology)
Chant
Chatter
Cheering
Chewing, mastication
Chicken, rooster
Child singing
Child speech, kid speaking
Children playing
Children shouting
Chime
Chink, clink
Chirp tone
Chirp, tweet
Choir
Chop
Chopping (food)
Chorus effect
Christian music
Christmas music
Chuckle, chortle
Church bell
Civil defense siren
Clang
Clapping
Clarinet
Classical music
Clatter
Clickety-clack
Clicking
Clip-clop
Clock
Cluck
Coin (dropping)
Computer keyboard
Conversation
Coo
Cough
Country
Cowbell
Crack
Crackle
Creak
Cricket
Croak
Crow
Crowd
Crowing, cock-a-doodle-doo
Crumpling, crinkling
Crunch
Crushing
Crying, sobbing
Cupboard open or close
Cutlery, silverware
Cymbal
Dance music
Dental drill, dentist's drill
Dial tone
Didgeridoo
Ding
Ding-dong
Disco
Dishes, pots, and pans
Distortion
Dog
Domestic animals, pets
Door
Doorbell
Double bass
Drawer open or close
Drill
Drip
Drum
Drum and bass
Drum kit
Drum machine
Drum roll
Dubstep
Duck
Echo
Effects unit
Electric guitar
Electric piano
Electric shaver, electric razor
Electric toothbrush
Electronic dance music
Electronic music
Electronic organ
Electronic tuner
Electronica
Emergency vehicle
Engine
Engine knocking
Engine starting
Environmental noise
Eruption
Exciting music
Explosion
Fart
Field recording
Filing (rasp)
Fill (with liquid)
Finger snapping
Fire
Fire alarm
Fire engine, fire truck (siren)
Firecracker
Fireworks
Fixed-wing aircraft, airplane
Flamenco
Flap
Flute
Fly, housefly
Foghorn
Folk music
Fowl
French horn
Frog
Frying (food)
Funk
Fusillade
Gargling
Gasp
Gears
Giggle
Glass
Glockenspiel
Goat
Gobble
Gong
Goose
Gospel music
Groan
Growling
Grunge
Grunt
Guitar
Gunshot, gunfire
Gurgling
Gush
Hair dryer
Hammer
Hammond organ
Hands
Happy music
Harmonic
Harmonica
Harp
Harpsichord
Heart murmur
Heart sounds, heartbeat
Heavy engine (low frequency)
Heavy metal
Helicopter
Hi-hat
Hiccup
Hip hop music
Hiss
Honk
Hoot
Horse
House music
Howl
Hubbub, speech noise, speech babble
Hum
Humming
Ice cream truck, ice cream van
Idling
Independent music
Insect
Inside, large room or hall
Inside, public space
Inside, small room
Jackhammer
Jazz
Jet engine
Jingle (music)
Jingle bell
Jingle, tinkle
Keyboard (musical)
Keys jangling
Knock
Laughter
Lawn mower
Light engine (high frequency)
Liquid
Livestock, farm animals, working animals
Lullaby
Machine gun
Mains hum
Mallet percussion
Mandolin
Mantra
Maraca
Marimba, xylophone
Mechanical fan
Mechanisms
Medium engine (mid frequency)
Meow
Microwave oven
Middle Eastern music
Moo
Mosquito
Motor vehicle (road)
Motorboat, speedboat
Motorcycle
Mouse
Music
Music for children
Music of Africa
Music of Asia
Music of Bollywood
Music of Latin America
Musical instrument
Narration, monologue
Neigh, whinny
New-age music
Noise
Ocean
Oink
Opera
Orchestra
Organ
Outside, rural or natural
Outside, urban or manmade
Owl
Pant
Patter
Percussion
Piano
Pig
Pigeon, dove
Ping
Pink noise
Pizzicato
Plop
Plucked string instrument
Police car (siren)
Pop music
Pour
Power tool
Power windows, electric windows
Printer
Progressive rock
Propeller, airscrew
Psychedelic rock
Pulleys
Pulse
Pump (liquid)
Punk rock
Purr
Quack
Race car, auto racing
Radio
Rail transport
Railroad car, train wagon
Rain
Rain on surface
Raindrop
Rapping
Ratchet, pawl
Rattle
Rattle (instrument)
Reggae
Reverberation
Reversing beeps
Rhythm and blues
Rimshot
Ringtone
Roar
Roaring cats (lions, tigers)
Rock and roll
Rock music
Rodents, rats, mice
Roll
Rowboat, canoe, kayak
Rub
Rumble
Run
Rustle
Rustling leaves
Sad music
Sailboat, sailing ship
Salsa music
Sampler
Sanding
Sawing
Saxophone
Scary music
Scissors
Scrape
Scratch
Scratching (performance technique)
Screaming
Sewing machine
Shatter
Sheep
Ship
Shofar
Shout
Shuffle
Shuffling cards
Sidetone
Sigh
Silence
Sine wave
Singing
Singing bowl
Single-lens reflex camera
Sink (filling or washing)
Siren
Sitar
Sizzle
Ska
Skateboard
Skidding
Slam
Slap, smack
Sliding door
Slosh
Smash, crash
Smoke detector, smoke alarm
Snake
Snare drum
Sneeze
Snicker
Sniff
Snoring
Snort
Sonar
Song
Soul music
Sound effect
Soundtrack music
Speech
Speech synthesizer
Splash, splatter
Splinter
Spray
Squawk
Squeak
Squeal
Squish
Static
Steam
Steam whistle
Steel guitar, slide guitar
Steelpan
Stir
Stomach rumble
Stream
String section
Strum
Subway, metro, underground
Swing music
Synthesizer
Synthetic singing
Tabla
Tambourine
Tap
Tapping (guitar technique)
Tearing
Techno
Telephone
Telephone bell ringing
Telephone dialing, DTMF
Television
Tender music
Theme music
Theremin
Throat clearing
Throbbing
Thump, thud
Thunder
Thunderstorm
Thunk
Tick
Tick-tock
Timpani
Tire squeal
Toilet flush
Tools
Toot
Toothbrush
Traditional music
Traffic noise, roadway noise
Train
Train horn
Train wheels squealing
Train whistle
Trance music
Trickle, dribble
Trombone
Truck
Trumpet
Tubular bells
Tuning fork
Turkey
Typewriter
Typing
Ukulele
Vacuum cleaner
Vehicle
Vehicle horn, car horn, honking
Vibraphone
Vibration
Video game music
Violin, fiddle
Vocal music
Wail, moan
Walk, footsteps
Water
Water tap, faucet
Waterfall
Waves, surf
Wedding music
Whack, thwack
Whale vocalization
Wheeze
Whimper
Whimper (dog)
Whip
Whir
Whispering
Whistle
Whistling
White noise
Whoop
Whoosh, swoosh, swish
Wild animals
Wind
Wind chime
Wind instrument, woodwind instrument
Wind noise (microphone)
Wood
Wood block
Writing
Yell
Yip
Yodeling
Zing
Zipper (clothing)
Zither
```
