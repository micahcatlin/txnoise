# Technical Design Document: Antigravity White Noise app (TX-6 Vibe)

This design document outlines the DSP architecture, the UI/UX specifications inspired by the Teenage Engineering TX-6, and the Android framework components for the Antigravity White Noise application.

---

## 1. System Architecture

The application uses an **Offline-First** model where the audio is generated and processed in real time entirely on-device, and the active configuration is saved locally.

```mermaid
graph TD
    A[Stored Audio Texture (5s White Noise Buffer)] -->|Continuous Loop| B[DSP Audio Graph]
    B --> C1[Band 1: Peaking EQ (60 Hz)]
    C1 --> C2[Band 2: Peaking EQ (150 Hz)]
    C2 --> C3[Band 3: Peaking EQ (400 Hz)]
    C3 --> C4[Band 4: Peaking EQ (1 kHz)]
    C4 --> C5[Band 5: Peaking EQ (2.5 kHz)]
    C5 --> C6[Band 6: Peaking EQ (6 kHz)]
    C6 --> C7[Band 7: Peaking EQ (14 kHz)]
    C7 -->|Continuous Float Stream| H[AudioTrack Output]
    
    I[Compose UI Screen] -->|State Flows| J[Foreground Audio Service]
    J -->|Dynamic Coefficient Updates| B
    
    K[Jetpack DataStore] <-->|Save/Load Configuration| I
```

### Components:
1. **Foreground Service**: Orchestrates the lifetime of the audio thread and manages a Media Notification, enabling background audio playback even when the screen is locked or the application is in the background.
2. **Audio Synthesis Thread**: A dedicated high-priority Kotlin thread that continuously loops the *Stored Audio Texture* through the DSP graph and writes the resulting PCM samples into a streaming `AudioTrack`.
3. **DSP Graph**: A series of seven biquad filter nodes configured in series. Filter coefficients are calculated dynamically on the fly whenever the UI faders are moved or a preset is loaded.
4. **Jetpack Compose UI**: A fully simulated Teenage Engineering TX-6 mixing panel.
5. **DataStore**: Simple, modern persistence using Preferences DataStore to save/restore:
   - Slider gains (7 floats in dB, range: -15.0 to +15.0)
   - Play/pause state
   - Active preset index (-1 for Custom, 0-4 for presets)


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

---

## 3. UI/UX Design & Aesthetic Specifications

The entire visual canvas will capture the physical design language of Teenage Engineering's TX-6: premium, bead-blasted industrial aluminum plates, retro OLED monochrome screens, tactile elements, and glowing indicators.

```
+-----------------------------------------------------------+
  TX-NOISE                                  [||||||||]     |
                                            [||||||||]     |
  PRESET: PINK                              OLED DISP.     |
                                            (200x100)      |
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
    | |   | |   | |   | |   | |   | |   | |                 |
    | |   | |   | |   | |   | |   | |   | |    Recessed     |
    |0|   |0|   |0|   |0|   |0|   |0|   |0|--  Tracks       |
    | |   | |   | |   | |   | |   | |   | |                 |
    | |   | |   | |   | |   | |   | |   | |                 |
                                                           |
   60Hz 150Hz 400Hz 1kHz 2.5kHz 6kHz 14kHz                 |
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
  - **Text**: Custom monospaced pixel fonts displaying the active preset name and a running clock (e.g. `TIME: 02:41`).
  - **Visualizer**: A pixelated waveform oscilloscope or rolling frequency bars reflecting the processed audio signal in real time.

### 3.2 Spectrum Display (Filter Effect)
- **Layout**: A second simulated OLED display, $200 	imes 100$ virtual pixels, positioned directly below the Status OLED display.
- **Canvas Resolution**: $200 	imes 100$ virtual pixels.
- **Content**: A cartesian plot showing the cumulative effect of all configured filters.
- **Axes**:
    - **X-axis**: Logarithmic scale from $0	ext{ Hz}$ to $15	ext{ kHz}$.
    - **Y-axis**: Represents the cumulative gain/attenuation at each frequency.
- **Visual Style**:
    - **Type**: A continuous line plot quantized to the virtual pixel grid.
    - **Rendering**: For each column of pixels, a single pixel is asserted to represent the truncated value of the attenuation curve at that X-coordinate.
    - **Smoothing**: No smoothing is applied to maintain a sharp, quantized, pixelated aesthetic.
- **Interaction**: Non-interactive; purely informational.

### 3.3 Dynamic Sliders (Faders)
- **Visuals**: Recessed dark-grey tracks with heavy inner drop shadows to make them feel carved out of the aluminum metal sheet. The knob cap will be rendered as a cylindrical silver fader with horizontal knurling.
- **Tick Marks**: A crisp, thin line at the **$0\text{ dB}$ center point**, labeled clearly with `0 dB` on the side.
- **Haptic Detent**: Utilizes Android's `Vibrator` or `PerformHapticFeedback` to trigger a subtle tick vibration the microsecond the fader crosses the $0\text{ dB}$ center line, simulating a physical center detent.
- **Animation**: When a preset button is tapped, faders animate rapidly to their target values using Compose's `animateFloatAsState` (approx. $300\text{ ms}$ duration with `FastOutSlowInEasing`).

### 3.4 Preset Selection Buttons
- **Physical Feel**: Styled as rectangular aluminum buttons with distinct dark bevel borders.
- **Depression Animation**: Pressing a button scales it down slightly ($0.95\times$) and shifts its inner gradient shadow to mimic real physical displacement.
- **Orange Accents**: Active preset buttons light up with a sharp, premium orange LED dot adjacent to their text.

### 3.5 Start/Stop Toggle Button
- **Aesthetic**: Styled exactly like the round orange silicon buttons on the TX-6.
- **Active State**: When turned "On", the button emits an orange radial outer glow, and its physical state is visibly depressed. When "Off", the button appears raised with a subtle top-lighting edge highlights.

---

## 4. Engineering & Implementation Checklist

- [ ] **DSP Module**:
  - `NoiseGenerator.kt` (Generates the 5s loopable PCM texture).
  - `BiquadFilter.kt` (Direct Form I difference equations, coefficient updates).
  - `AudioGraph.kt` (Chains 7 filters together and streams float arrays).
- [ ] **Background Framework**:
  - `AudioService.kt` (Foreground Service running the low-latency thread).
  - `NotificationHelper.kt` (Builds media control style background notification).
- [ ] **State & Storage**:
  - `AudioSettingsRepository.kt` (DataStore save/load of gains, preset, and playback state).
- [ ] **UI Layer**:
  - `OledDisplayView.kt` (Monochrome canvas rendering at 200x100 virtual pixels, draws pixel text and visualizer)
  - `SpectrumDisplayView.kt` (New: Monochrome canvas rendering for the filter spectrum effect)
  - `FaderView.kt` (Custom canvas fader with 3D shadows, metallic gradient knobs, and haptic center feedback)
  - `PresetButtonRow.kt` (Mechanical depressable buttons with orange LED indicator dots)
  - `PowerToggleButton.kt` (Teenage Engineering style tactile glowing circular button)
