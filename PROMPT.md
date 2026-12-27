# Snoring Detection Android App Specification

Build an Android application in Kotlin and Jetpack Compose that detects snoring in real time using the **YAMNet** audio classification model integrated via the **TensorFlow Lite Audio Task Library**.

---

## 1. Core Audio Classification Requirements

- **Model & Library**: Integrate **YAMNet** (`yamnet.tflite`) using the **TensorFlow Lite Audio Task Library** (`org.tensorflow:tensorflow-lite-task-audio`).
- **Monitoring Control**: Provide a primary **"Start Monitoring"** button that starts live microphone audio classification (and toggles to **"Stop Monitoring"** while active). Handle required runtime permissions (`RECORD_AUDIO` and `POST_NOTIFICATIONS` on Android 13+) gracefully.
- **Live Classification Display**:
  - Whenever any sound is detected and recognized by YAMNet, display the classification name in real time (e.g., Snoring, Speech, Singing, Crying, etc.).
  - If the detected sound cannot be classified by the model (e.g., no class exceeds the confidence threshold), display the label **`Unknown sound`**.

---

## 2. Snore Detection Rules & Configurable Thresholds

- **Consecutive Snores Slider**:
  - Integer slider with a **default value of `2`** and a **maximum value of `5`** (range `1` to `5`).
- **Detection Time Window Slider**:
  - Integer slider with a **default value of `10` seconds** and a **maximum value of `30` seconds** (range `1` to `30` seconds).
- **Exact Snore Counting (No Off-by-One / Frame Double-Counting)**:
  - The number of distinct snores required to trigger an alert **must exactly match the slider setting** (e.g., if set to `2`, exactly 2 distinct snores trigger the alert—not 1; if set to `3`, exactly 3 distinct snores trigger the alert—not 2).
  - Deduplicate overlapping YAMNet inference frames from a single continuous snore (e.g., via rising-edge detection and a minimum inter-snore refractory gap) so one physical snore spanning multiple inference buffers is counted only once.
  - Count consecutive snores occurring within the configured rolling time window; expire snores older than the window and reset the streak if interrupted by a distinct non-snoring sound.
- **Post-Alert Cooldown**:
  - Immediately after triggering an alert, **wait 10 seconds** before resuming snore detection and counting the next snoring sequence.

---

## 3. Alerts & Status Bar Notification Behavior

Whenever the configured number of consecutive snores is detected within the configured time window, perform all three actions:

1. **Play an audible alert sound**.
2. **Vibrate the phone**.
3. **Generate a notification for the Android status bar**.

- **No Notification Accumulation**: Every new snore alert notification sent to the Android status bar must **delete or overwrite the previous alert notification** (by cancelling and/or reusing a single constant alert notification ID) so notifications never accumulate in the status bar.

---

## 4. Background Execution & Wake Lock

- When **"Start Monitoring"** begins, keep the phone alive and continue monitoring **even when the screen is turned off**.
- **The device must not sleep while monitoring**: run the audio pipeline inside a foreground service (`foregroundServiceType="microphone"`) and hold a `PowerManager.PARTIAL_WAKE_LOCK` for the duration of monitoring.
- Release the wake lock and stop the foreground service cleanly when monitoring stops.

---

## 5. Snore-Only Detection Log & Logging Toggle

- **Snore-Only Log**: The detection log must list **only snoring sounds**, adding an entry **only when a distinct snore is detected** (do not log non-snoring sounds or update the log every second).
- **Enable/Disable Logging Button**: Provide a button to toggle logging on or off.
  - **Default state**: Logging is **enabled**.
  - When disabled, newly detected snores are not appended to the log (while live classification and snore alerts continue operating normally).

---

## 6. "Sounds" Modal Dialog

- Provide a button labeled **"Sounds"**.
- When clicked, open a **modal dialog** displaying the complete list of all 521 YAMNet sound classes below, rendered **without leading dashes**:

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
