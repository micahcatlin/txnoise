# Technical Design Document: TX-NOISE

**TX-NOISE** (short for "Transmit Noise") is a white noise app for Android. This design document outlines its DSP architecture, its UI/UX specifications, and the Android framework components it is built from.

---

## 1. System Architecture

The application uses an **Offline-First** model where the audio is generated and processed in real time entirely on-device, and the active configuration is saved locally.

```mermaid
graph TD
    A[Stored Audio Texture (5s White Noise Buffer)] -->|Continuous Loop| B[DSP Audio Graph]
    B --> HR[Headroom (-25 dB, fixed)]
    HR --> C1[Band 1: Peaking EQ (60 Hz)]
    C1 --> C2[Band 2: Peaking EQ (150 Hz)]
    C2 --> C3[Band 3: Peaking EQ (400 Hz)]
    C3 --> C4[Band 4: Peaking EQ (1 kHz)]
    C4 --> C5[Band 5: Peaking EQ (2.5 kHz)]
    C5 --> C6[Band 6: Peaking EQ (6 kHz)]
    C6 --> C7[Band 7: Peaking EQ (14 kHz)]
    C7 --> S[Safety Low-Pass (12 kHz, 6th order, fixed)]
    S -->|Continuous Float Stream| H[AudioTrack Output]
    L[Modulation LFO] -.->|Per-block gain offsets for enabled bands| B
    
    I[Compose UI Screen] -->|State Flows| J[Foreground Audio Service]
    J -->|Dynamic Coefficient Updates| B
    
    K[Jetpack DataStore] <-->|Save/Load Configuration| I
```

### Components:
1. **Foreground Service**: Orchestrates the lifetime of the audio thread and manages a Media Notification, enabling background audio playback even when the screen is locked or the application is in the background. It owns the media session and stops playback when audio focus is lost or headphones are disconnected (§2.8).
2. **Audio Synthesis Thread**: A dedicated high-priority Kotlin thread that continuously loops the *Stored Audio Texture* through the DSP graph and writes the resulting PCM samples into a streaming `AudioTrack`.
3. **DSP Graph**: A series of seven biquad filter nodes configured in series. Filter coefficients are calculated dynamically on the fly whenever the UI faders are moved or a preset is loaded, and once per audio block for the bands that Modulation is moving (§2.5).
4. **Jetpack Compose UI**: A simulated hardware mixing console.
5. **DataStore**: Simple, modern persistence using Preferences DataStore to save/restore:
   - Slider gains (7 floats in dB, range: -15.0 to +15.0)
   - Play/pause state
   - Active preset index (-1 for Custom, 0-4 for presets)
   - Modulation settings: on/off, depth, period, and which of the 7 bands it moves (§2.5)


---

## 2. DSP & Audio Engineering Specifications

### 2.1 Stored Audio Texture (Noise Generator)
To optimize performance and avoid calling random number generators at 44.1 kHz on the JVM, we pre-allocate a **5-second White Noise Texture Buffer** at startup:
- **Sample Rate ($f_s$)**: $44100\text{ Hz}$
- **Channels**: $1\text{ (Mono)}$
- **Total Samples**: $5 \times 44100 = 220,500\text{ floats}$
- **Generation**: Uniform pseudorandom numbers in the range $[-1.0, 1.0]$.
- **Streaming**: The audio thread loops through this buffer with a read index:
  $$\text{sample} = \text{buffer}[i \pmod{220500}]$$

### 2.2 7-Band Equalizer Specifications
The seven bands are spaced roughly logarithmically, about 1.3 octaves apart, and are
applied in series (`AudioGraph.kt`). All seven are peaking filters. Gains range from
$-15$ to $+15\text{ dB}$.

| Band | Filter      | $f_c$     | $Q$    | Fader label |
|------|-------------|-----------|--------|-------------|
| 1    | Peaking EQ  | 60 Hz     | 1.0    | 60Hz        |
| 2    | Peaking EQ  | 150 Hz    | 1.0    | 150Hz       |
| 3    | Peaking EQ  | 400 Hz    | 1.0    | 400Hz       |
| 4    | Peaking EQ  | 1 kHz     | 1.0    | 1kHz        |
| 5    | Peaking EQ  | 2.5 kHz   | 1.0    | 2.5kHz      |
| 6    | Peaking EQ  | 6 kHz     | 1.0    | 6kHz        |
| 7    | Peaking EQ  | 14 kHz    | 0.7071 | 14kHz       |

`BiquadFilter` also implements low-shelf and high-shelf types (§2.3 B and C), but no
band uses them at present. An earlier revision of this document specified a
high-shelf for the top band. The implementation uses a broad peaking filter
($Q = 0.7071$) instead.

### 2.3 Biquad Filter Equations (RBJ Formulas)
Each filter implements a second-order IIR direct form difference equation:
$$y[n] = b_0 x[n] + b_1 x[n-1] + b_2 x[n-2] - a_1 y[n-1] - a_2 y[n-2]$$
*(Note: Coefficients are pre-divided by $a_0$)*

For gain $G$ in dB and quality factor $Q$:
- Let $A = 10^{G/40}$
- Let $\omega_0 = 2\pi f_c / f_s$
- Let $\alpha = \sin(\omega_0) / (2Q)$

#### A. Peaking EQ Coefficients (all seven bands):
$$b_0 = \frac{1 + \alpha A}{1 + \alpha / A}, \quad b_1 = \frac{-2\cos\omega_0}{1 + \alpha / A}, \quad b_2 = \frac{1 - \alpha A}{1 + \alpha / A}$$
$$a_1 = \frac{-2\cos\omega_0}{1 + \alpha / A}, \quad a_2 = \frac{1 - \alpha / A}{1 + \alpha / A}$$

#### B. Low-Shelf Coefficients (implemented, currently unused):
$$\beta = 2\sqrt{A}\alpha$$
$$a_0 = (A+1) + (A-1)\cos\omega_0 + \beta$$
$$b_0 = \frac{A \left[ (A+1) - (A-1)\cos\omega_0 + \beta \right]}{a_0}, \quad b_1 = \frac{2A \left[ (A-1) - (A+1)\cos\omega_0 \right]}{a_0}, \quad b_2 = \frac{A \left[ (A+1) - (A-1)\cos\omega_0 - \beta \right]}{a_0}$$
$$a_1 = \frac{-2 \left[ (A-1) + (A+1)\cos\omega_0 \right]}{a_0}, \quad a_2 = \frac{(A+1) + (A-1)\cos\omega_0 - \beta}{a_0}$$

#### C. High-Shelf Coefficients (implemented, currently unused):
$$\beta = 2\sqrt{A}\alpha$$
$$a_0 = (A+1) - (A-1)\cos\omega_0 + \beta$$
$$b_0 = \frac{A \left[ (A+1) + (A-1)\cos\omega_0 + \beta \right]}{a_0}, \quad b_1 = \frac{-2A \left[ (A-1) + (A+1)\cos\omega_0 \right]}{a_0}, \quad b_2 = \frac{A \left[ (A+1) + (A-1)\cos\omega_0 - \beta \right]}{a_0}$$
$$a_1 = \frac{2 \left[ (A-1) - (A+1)\cos\omega_0 \right]}{a_0}, \quad a_2 = \frac{(A+1) - (A-1)\cos\omega_0 - \beta}{a_0}$$

### 2.4 Preset Targets
Pressing a preset button sets all 7 faders (60 Hz → 14 kHz) to these gains, as defined
in `AudioService.presetConfigurations`:
*   **White**: $[0, 0, 0, 0, 0, 0, 0]\text{ dB}$ (flat spectrum)
*   **Pink**: $[6, 3, 1, 0, -1, -3, -6]\text{ dB}$ (soft roll-off)
*   **Brown**: $[12, 8, 4, 0, -4, -8, -12]\text{ dB}$ (steep low pass)
*   **Blue**: $[-6, -3, 0, 3, 6, 9, 12]\text{ dB}$ (bright high pass)
*   **Grey**: $[2, 1.5, 1, 0, 1, 1.5, 2]\text{ dB}$ (inverted equal-loudness)

Moving any fader so the gains no longer match a preset exactly switches the display to
**Custom** (preset index $-1$).

Presets set only the fader gains. They don't change any Modulation setting, and
Modulation never affects which preset is shown, because presets are matched against the
faders' set values (§2.5).

### 2.5 Modulation (LFO)
**Modulation** slowly sweeps the gain of selected bands up and down around their fader
settings, so the noise gently changes color over time instead of staying fixed. It is
driven by a low-frequency oscillator (LFO).

**Controls** (UI in §3.6):

| Control          | Range                       | Default | Meaning |
|------------------|-----------------------------|---------|---------|
| `MOD` toggle     | on / off                    | off     | Turns Modulation on or off for all bands |
| Band toggles (7) | on / off per band           | all on  | Which bands Modulation moves |
| `DEPTH` slider   | 0 – 6 dB                    | 3 dB    | How far each band swings above and below its fader setting |
| `PERIOD` slider  | 4 – 120 s, logarithmic      | 20 s    | Time for one full cycle |

**Gain of each band.** For band $i$ ($i = 0 \dots 6$, 60 Hz to 14 kHz) with fader setting
$G_i$, at playback time $t$:

$$G_i^{\text{eff}}(t) = \text{clamp}\left(G_i + D \cdot \sin\left(\frac{2\pi t}{T} - \frac{2\pi i}{7}\right),\ -15,\ +15\right)\ \text{dB}$$

where $D$ is the depth and $T$ the period. A band whose toggle is off, or every band
when `MOD` is off, uses $G_i$ unchanged.

- **Rolling wave.** Each band lags its lower neighbor by $1/7$ of a cycle, so the peak
  of the boost travels from the low bands to the high bands and wraps around, rather
  than every band rising and falling together. The phase offsets are fixed: `PERIOD`
  is the only timing control.
- **Fader settings are untouched.** Modulation never changes the stored fader gains,
  the knob positions or the dB readouts. Moving a fader during Modulation moves the
  center that band swings around.
- **Clamping.** Swings are clamped to the faders' $\pm 15$ dB range, so a band set near
  the top or bottom swings less on that side.

**Where it runs.** The audio thread computes $G_i^{\text{eff}}$ once per block (512
samples, about 11.6 ms) and updates those bands' coefficients before processing the
block. Even the largest step this produces is far too small to hear as zipper noise:
at the fastest setting (6 dB depth, 4 s period) a band moves at most
$2\pi \cdot 6 / 4 \cdot 0.0116 \approx 0.11$ dB per block.

**Timing.** $t$ is counted in audio samples, so it advances only while playing. It
resets to 0 when playback starts, and the depth ramps in from zero over 1 s. While
stopped, the effective gains are the fader settings. Turning `MOD` on or off ramps $D$
from or to zero over 1 s, so the sound never jumps. Turning a single band on or off
ramps it the same way. Changing `DEPTH` or `PERIOD` takes effect at once, and a `PERIOD` change
keeps the current phase (it changes the speed, not the position in the cycle), so it
doesn't jump either.

**Shown on screen.** `AudioService` publishes the effective gains about 30 times a
second, and the spectrum display (§3.2) draws the curve from them, so the curve moves
with the sound while the faders stay still.

**Saved settings.** Modulation settings are saved with the fader gains (DataStore keys
`mod_enabled`, `mod_depth_db`, `mod_period_s`, and `mod_bands` as a 7-bit mask, bit 0 =
60 Hz) and restored at launch.

### 2.6 Hearing-Safety Low-Pass
After the seven bands, every sample passes through a fixed low-pass filter
(`AudioGraph.safetyFilters`). No setting changes it, and it is always on.

- **Filter:** 6th-order Butterworth, $f_c = 12\text{ kHz}$, built from three RBJ low-pass
  biquads with $Q = 1/(2\sin((2k+1)\pi/12))$ for $k = 0, 1, 2$ (0.518, 0.707, 1.932).
- **Response:** flat to about 10 kHz ($-0.1$ dB), $-3$ dB at 12 kHz, about $-16$ dB at
  14 kHz, $-24$ dB at 15 kHz and $-56$ dB at 18 kHz.
- **Why:** the noise texture is flat up to 22.05 kHz, so without this stage about 32 %
  of White's power was above 15 kHz, more than any labeled band. With it, that share is
  about 0.02 %, and in every preset and fader setting the power above 15 kHz is at least
  20 dB below the loudest labeled band.
- **Order in the chain:** it runs last, so it would also remove high harmonics if a stage
  ever hit the $\pm 2$ clamp in `BiquadFilter.process`. Since the headroom stage (§2.7)
  was added, no setting does.
- **Effect on the 14 kHz fader:** that band now mostly shapes 9–12 kHz. Its centre is
  about 16 dB down after the low-pass.

`OutputSpectrumTest` checks all of this by rendering audio through the graph and
measuring it with an FFT (Welch's method). It tests that each fader raises its own
band, that a full-scale tone at maximum boost comes out without harmonics, the low-pass response, and the
power above 15 kHz for every preset and the worst-case settings. It prints a table of
power per band.

### 2.7 Headroom
The noise texture already reaches full scale ($\pm 1.0$), so before this stage any boost
clipped at the device. Blue clipped 31 % of its samples and All +15 clipped 49 %, and the
clipping put high-frequency energy back above the safety low-pass (§2.6). `AudioGraph`
now multiplies every sample by a fixed `HEADROOM_DB` $= 25$ dB of attenuation
(gain $\approx 0.056$) before the EQ.

- **Sizing:** with no headroom, the worst linear peak over every fader setting tested is
  about $14.5$ ($+23.2$ dBFS), at 60 Hz $-15$ dB with all other bands $+15$ dB. 25 dB of
  attenuation brings it to $0.81$ ($-1.8$ dBFS). The largest value inside any stage is
  $1.08$, well below the $\pm 2$ clamp in `BiquadFilter.process`. So nothing clips, and the
  chain stays linear at every setting.
- **Cost:** everything is 25 dB quieter in digital terms. White is about $-29$ dB
  relative to a full-scale sine. Listeners make up the difference with the device volume,
  which keeps the loudest setting under the system volume limits.
- **Tested by** `OutputHeadroomTest`. It renders the full 5 s loop for all 128
  combinations of faders at $\pm 15$ dB, the presets, each band alone at $+15$, and
  200 random settings. It requires every output peak to be below $-1$ dBFS and every
  stage to be below the clamp.

### 2.8 Media Session and Interruptions
Playback can be started and stopped from outside the app, and it stops by itself when
something else needs the audio output. It never starts again by itself: only a Play
command does that.

**Media session.** `AudioService` owns a `MediaSessionCompat` (`androidx.media`) for its
whole lifetime and links it to the playback notification. This gives the lock-screen and
quick-settings media controls, wired and Bluetooth headset buttons, and Wear OS controls.

- **Commands:** Play, Pause, Play/Pause and Stop. The app has no separate pause, so Pause
  and Stop both stop playback, the same as the `STOP` button. All settings stay as they
  are, so Play brings back the same sound. Modulation restarts its cycle (§2.5).
- **State:** `PLAYING` while playing, otherwise `PAUSED`, so the system media controls
  stay on screen with a Play button. `STOPPED` would hide them.
- **Metadata:** title `TX-NOISE`, artist the preset name (`White` … `Grey`, or `Custom`).
- **Not supported:** Android Auto (it needs a `MediaBrowserService`), and restarting
  playback from a headset button after the service has ended.

**Headphones disconnected.** While playing, the service listens for
`AudioManager.ACTION_AUDIO_BECOMING_NOISY`, which the system sends when wired headphones
are unplugged or a Bluetooth audio device disconnects. It stops playback, so the noise
never suddenly comes out of the speaker. Reconnecting does not restart it.

**Audio focus.** Before playing, the service requests audio focus (`AUDIOFOCUS_GAIN`,
usage media). Then:

| Event | Result |
|-------|--------|
| Request denied, for example during a phone call | Playback doesn't start |
| `AUDIOFOCUS_LOSS`: another app starts playing media | Stop |
| `AUDIOFOCUS_LOSS_TRANSIENT`: incoming call, voice assistant | Stop, no restart when it ends |
| `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK`: notification sound, navigation prompt | Keep playing; the system lowers the volume briefly |

Focus is abandoned whenever playback stops. `PlaybackInterruptions` implements the focus
and headphone handling and is unit tested.

**Saved play state.** The service saves the play state (§1, DataStore) every time
playback starts or stops, whatever caused it. So a stop from the notification, a headset
button, a disconnect or a call is remembered, and the next launch doesn't start playing.

---

## 3. UI/UX Design & Aesthetic Specifications

The entire visual canvas takes the form of a compact hardware mixer: premium, bead-blasted industrial aluminum plates, retro OLED monochrome screens, tactile elements, and glowing indicators.

```
+-----------------------------------------------------------+
  TX-NOISE                                  TIME: 02:41    |
  PRESET: PINK                              OLED DISP.     |
  STATE: RUNNING                            (200x100)      |
+-----------------------------------------------------------+
  SPECTRUM DISPLAY                            (200x100)     |
  (Visual representation of filter effect)                   |
+-----------------------------------------------------------+
                                                           |
  [WHITE]   [PINK]   [BROWN]   [BLUE]   [GREY]             |
  Preset Buttons (Depressable, mechanical tactile vibe)    |
                                                           |
+-----------------------------------------------------------+
  FADERS                                                   |
   60Hz 150Hz 400Hz 1kHz 2.5kHz 6kHz 14kHz                 |
    | |   | |   | |   | |   | |   | |   | |                 |
    | |   | |   | |   | |   | |   | |   | |    Recessed     |
    |0|   |0|   |0|   |0|   |0|   |0|   |0|--  Tracks       |
    | |   | |   | |   | |   | |   | |   | |                 |
   +0.0  +0.0  +0.0  +0.0  +0.0  +0.0  +0.0                |
    (o)   (o)   (o)   (o)   (o)   (o)   (o)   Band toggles  |
+-----------------------------------------------------------+
  [MOD o]   DEPTH  ======o==========   3.0dB               |
            PERIOD ========o========     20s               |
+-----------------------------------------------------------+
                                                                   |
                      (( START/STOP ))                     |
                   Circular Glowing Toggle                 |
                                                           |
+-----------------------------------------------------------+
```

### 3.1 Simulated OLED Display (Status)
- **Layout**: Positioned at the top of the interface, spanning the full width.
- **Canvas Resolution**: $200 \times 100$ virtual pixels. 
- **Styling**: Sleek monochrome dark blue/black background with high-contrast sharp white/cyan glowing pixels.
- **Graphics**: 
  - **Text**: Custom monospaced pixel fonts displaying the active preset name, the playback state and a running clock (e.g. `TIME: 02:41`) in the top-right corner.

### 3.2 Spectrum Display (Filter Effect)
- **Layout**: A second simulated OLED display, $200 \times 100$ virtual pixels, positioned directly below the Status OLED display.
- **Canvas Resolution**: $200 \times 100$ virtual pixels.
- **Content**: A cartesian plot showing the cumulative effect of all configured filters. While Modulation is moving bands (§2.5), the curve is drawn from the effective gains and moves with the sound.
- **Axes**:
    - **X-axis**: Logarithmic scale from $0\text{ Hz}$ to $15\text{ kHz}$.
    - **Y-axis**: Represents the cumulative gain/attenuation at each frequency.
- **Visual Style**:
    - **Type**: A continuous line plot quantized to the virtual pixel grid.
    - **Rendering**: For each column of pixels, a single pixel is asserted to represent the truncated value of the attenuation curve at that X-coordinate.
    - **Smoothing**: No smoothing is applied to maintain a sharp, quantized, pixelated aesthetic.
- **Interaction**: Non-interactive; purely informational.

### 3.3 Dynamic Sliders (Faders)
- **Height**: The track is 180 dp tall when the screen has room, and shrinks to no less
  than 120 dp so the console, including the Modulation controls (§3.6), fits on short
  screens. When even 120 dp tracks don't fit, as on a tablet in landscape, the spacing
  between the console's sections and around its edges tightens too. If it still doesn't
  fit, the console scrolls vertically.
- **Visuals**: Recessed dark-grey tracks with heavy inner drop shadows to make them feel carved out of the aluminum metal sheet. The knob cap will be rendered as a cylindrical silver fader with horizontal knurling.
- **Tick Marks**: A crisp, thin line at the **$0\text{ dB}$ center point**, labeled clearly with `0 dB` on the side.
- **Animation**: When a preset button is tapped, faders animate rapidly to their target values using Compose's `animateFloatAsState` (approx. $300\text{ ms}$ duration with `FastOutSlowInEasing`).

### 3.4 Preset Selection Buttons
- **Physical Feel**: Styled as rectangular aluminum buttons with distinct dark bevel borders.
- **Depression Animation**: Pressing a button scales it down slightly ($0.95\times$) and shifts its inner gradient shadow to mimic real physical displacement.
- **Orange Accents**: Active preset buttons light up with a sharp, premium orange LED dot adjacent to their text.

### 3.5 Start/Stop Toggle Button
- **Aesthetic**: Round orange silicone buttons, like those on compact hardware mixers.
- **Active State**: When turned "On", the button emits an orange radial outer glow, and its physical state is visibly depressed. When "Off", the button appears raised with a subtle top-lighting edge highlights.

### 3.6 Modulation Controls
Behavior is specified in §2.5. The controls sit in two places:

- **Band toggles**: a row of 7 small round LED buttons, one directly under each fader's
  dB readout. Lit orange when that band is enabled for Modulation, dark when not. They
  stay tappable while `MOD` is off; when `MOD` is off, lit LEDs are drawn dimmed to show
  they have no effect yet.
- **Modulation panel**: below the faders and above Start/Stop, full console width.
  - **`MOD` button** on the left, styled like the preset buttons with the same orange
    LED dot, lit while Modulation is on.
  - **`DEPTH` and `PERIOD`**: two horizontal sliders stacked to the right of `MOD`, with
    the label on the left and the value on the right (`3.0dB`, `20s`). They use the
    faders' recessed track and silver knob, turned sideways and smaller. Both stay
    adjustable while `MOD` is off.
- **Accessibility and tests**: each control has a content description (for example
  "60Hz modulation", "Modulation depth") and a stable test tag (`mod_band_0`…`mod_band_6`,
  `mod_toggle`, `mod_depth`, `mod_period`). The sliders support the semantics
  `setProgress` action, like the faders.
- **OLED**: unchanged. The lit `MOD` LED and the moving spectrum curve show that
  Modulation is running.

---

## 4. Engineering & Implementation Checklist

- [ ] **DSP Module**:
  - `NoiseGenerator.kt` (Generates the 5s loopable PCM texture).
  - `BiquadFilter.kt` (Direct Form I difference equations, coefficient updates).
  - `AudioGraph.kt` (Chains 7 filters together and streams float arrays).
  - `Modulation.kt` (Settings data class and the pure function computing effective gains from settings, fader gains and time; unit tested).
- [ ] **Background Framework**:
  - `AudioService.kt` (Foreground Service running the low-latency thread).
  - `NotificationHelper.kt` (Builds media control style background notification).
  - `PlaybackInterruptions.kt` (Audio focus and headphone-disconnect handling; stops playback, never restarts it).
- [ ] **State & Storage**:
  - `AudioSettingsRepository.kt` (DataStore save/load of gains, preset, playback state, and Modulation settings).
- [ ] **UI Layer**:
  - `OledDisplayView.kt` (Monochrome canvas rendering at 200x100 virtual pixels, draws pixel text)
  - `SpectrumDisplayView.kt` (New: Monochrome canvas rendering for the filter spectrum effect)
  - `FaderView.kt` (Custom canvas fader with 3D shadows and metallic gradient knobs)
  - `PresetButtonRow.kt` (Mechanical depressable buttons with orange LED indicator dots)
  - `ModulationControls.kt` (Band LED toggles, `MOD` button, and the horizontal `DEPTH` and `PERIOD` sliders)
  - `PowerToggleButton.kt` (Tactile glowing circular button)
