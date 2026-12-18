# Karma Technical Overview

[Back to README](README.en.md) · [中文](技术说明.md)

This document covers Karma's architecture, process topology, module implementation details, security boundaries, and implementation roadmap. For features, installation, and usage notes, see the [README](README.en.md).

Karma follows a “single product, shared core, two native executors” architecture. The UI, policies, AI, and data formats can be shared, while screen capture, process control, network filtering, background persistence, and device management must use native capabilities supported by each platform. The Windows executor is implemented today; the macOS parts describe the design.

## Repository Layout

| Path | Contents |
| --- | --- |
| `crates/karma-*` | Shared Rust libraries: domain model, policy, AI/ONNX, evidence encryption, IPC, enforcement, service core, updates, and Windows platform integration |
| `apps/karma-agent-windows` | Windows session agent: multi-display capture, foreground-window attribution, ONNX inference |
| `apps/karma-service-windows` | Windows privileged service `KarmaService` and `KarmaControl` |
| `apps/karma-ui` | Tauri + React management console (TypeScript in `src/`, Rust in `src-tauri/`) |
| `apps/karma-android` | Android client (Gradle project: Kotlin + Compose app module `app/`, UniFFI bindings module `core/`) |
| `crates/karma-mobile-ffi` | Mobile UniFFI export layer: risk fusion, policy decisions, administrator password, and audit |
| `assets/` | Model manifests and keyword lists |
| `tools/` | OCR model export, keyword-list generation, and Windows test-bundle packaging |
| `docs/` | Design documents, installation guide, and hardware acceptance checklists |
| `release/windows-x64-test/` | Generated cloneable Windows test bundle |

## Development and Builds

The Rust workspace uses the Rust 2024 edition with the toolchain pinned to Rust 1.85.

```bash
cargo build --workspace                                   # build all Rust members
cargo test --workspace                                    # run unit and integration tests
cargo fmt --all -- --check                                # check formatting
cargo clippy --workspace --all-targets -- -D warnings     # no Clippy warnings
cargo check --workspace --all-targets --target x86_64-pc-windows-msvc   # validate Windows-only APIs

cd apps/karma-ui && npm ci && npm run dev                 # start the frontend dev server
cd apps/karma-ui && npm run build                         # type-check and build the frontend
cd apps/karma-ui && npm run tauri -- dev                  # run the desktop app

python3 -m unittest discover -s tools/ocr-export/tests        # OCR exporter tests
python3 tools/keyword-lists/build_title_keywords.py           # regenerate keyword JSON after editing the CSV
bash tools/package-windows-test/test_bundle_contract.sh       # validate the Windows bundle contract

cargo test -p karma-mobile-ffi                                # mobile core, including desktop/Android decision parity
cd apps/karma-android && gradle assembleDebug testDebugUnitTest   # build the Android APK and run JVM unit tests
gradle -Pkarma.signing=<properties> assembleRelease lintRelease  # signed, R8-minified release APK (apps/karma-android/README.md)
```

Tests on a macOS development machine and cross-compilation prove only that algorithms and API signatures are correct; changes to Windows capture, GPU, or ONNX code require hardware evidence from the relevant `docs/*acceptance.md` checklist.

## Design Principles

- Local first: screen images are processed in memory by default and are neither uploaded nor saved in their original form.
- Timely enforcement: continuous-frame detection replaces infrequent screenshots, with a target response time of 1–3 seconds after high-risk content appears.
- Independent multi-display processing: each display is captured, inferred, and tracked independently.
- Least privilege: the management UI holds no system privileges; privileged operations may be performed only by a signed service.
- No HTTPS decryption: no self-signed root certificate is installed, and no global HTTPS man-in-the-middle proxy is used.
- Layered protection: ordinary password protection, system-service self-recovery, and device management provide progressively stronger enforcement.
- Auditable: every policy change and enforcement action produces a structured event, without recording sensitive screen content or complete browsing activity.

## Overall Architecture

```text
Tauri + TypeScript management UI
              │ authenticated local IPC
              ▼
          Shared Rust core
  ┌─────────────────────────────┐
  │ ONNX pornography detection  │
  │ Time and app policy engine  │
  │ Continuous-frame state      │
  │ machine                     │
  │ SQLite, encryption, audit   │
  │ logs                        │
  │ Configuration validation    │
  │ and unified IPC protocol    │
  └─────────────────────────────┘
         │                 │
         ▼                 ▼
 macOS session agent    Windows session agent
 ScreenCaptureKit       Windows.Graphics.Capture
 NSWorkspace            Win32 / WinRT
         │                 │
         ▼                 ▼
 macOS privileged       Windows privileged
 executor               service
 LaunchDaemon           Windows Service
 Endpoint Security      WFP / App Control
 Network Extension      Optional signed driver
         │                 │
         └──── MDM / device policy ────┘
```

The management UI, session agent, and privileged executor must run as separate processes. The system service runs in a privileged context, but screen capture can occur only in the user's graphical session. A Windows Session 0 service or macOS LaunchDaemon must not be treated as a screen-capture process.

## Process Topology

### Windows

```text
KarmaService.exe                 LocalSystem, starts automatically at boot
  ├─ Policy enforcement and watchdog
  ├─ WFP/firewall rule management
  ├─ Application enforcement and service recovery
  └─ Starts and validates, for every signed-in session:
       KarmaAgent.exe            Current user session
         ├─ Multi-display capture
         ├─ Foreground window/PID attribution
         ├─ ONNX inference
         └─ Communication with the UI and Service

KarmaUI.exe                      Tauri management UI, started on demand
```

### macOS

```text
com.karma.daemon                 LaunchDaemon, root
  ├─ Policy enforcement and watchdog
  ├─ Network Extension management
  ├─ System Extension coordination
  └─ Validates the signed-in session agent

KarmaAgent.app                   Current graphical user session
  ├─ ScreenCaptureKit multi-display capture
  ├─ Foreground application attribution
  ├─ ONNX inference
  └─ Management UI

KarmaEndpointExtension           Endpoint Security System Extension
```

## Shared Core

The shared core is written in Rust and produces native libraries for Windows and macOS. It can also be loaded by the session agent as a separate process.

### Policy Engine

The unified engine supports:

- Allowed and blocked time ranges for all seven days of the week at 15-minute granularity.
- Built-in Browser, Media player, Game, and Other application categories, plus administrator-defined categories (`policy.applicationCategories`); each application rule's `category` names one of them.
- Rules based on application path, bundle ID, publisher signature, and file hash.
- Blocklists, allowlists, and a default policy.
- Browser-domain allowlists and blocklists. An allowlisted domain always wins; a blocklisted
  domain closes immediately without waiting for an image-risk threshold.
- Foreground-window title matching with a versioned explicit-content list of 2,542 terms in 26
  languages plus 1,809 adult video code prefixes (`assets/keyword-lists/`). Each term has a
  category (sexual activity, body parts, or video code), a match mode (whole word, contains, word
  prefix, or code pattern), and a confidence: strict terms are always active, while terms that
  also appear in ordinary titles (such as “奶” or “adult”) are off by default and can be turned
  on. Among the ordinary terms, 1,590 are strict and 952 are prone to false positives. Administrators can add their own terms to the
  built-in list with a language, category, and match mode; added terms are always active. Console
  custom high-risk and sensitive keywords also join matching, and exemption keywords suppress
  matches. The console keyword page filters the built-in list by language, category, and
  confidence, and supports adding, editing, enabling, deleting, and searching custom keywords.
  Video codes match titles in any language, so the page lists them in a group of their own, each
  prefix followed by `-###` for its digits with matching examples on hover; adding a code does not
  ask for a language. Titles and keywords are normalized with NFKC, lowercased, and folded from Traditional to Simplified Chinese one character at a time (`assets/keyword-lists/traditional-to-simplified.txt`, from OpenCC), so `內射` matches `内射`.
- The video-code category always uses code-pattern matching: the title must contain the prefix
  (not directly preceded by an ASCII letter or digit), an optional hyphen (one space is allowed on
  either side of it, or between prefix and digits when there is no hyphen), and exactly three or
  four digits (not followed by another digit). `SSIS-123`, `SSIS 123`, `SSIS123`, `SSIS - 123`, and
  `三上悠亚SSIS-123C` match; `SSIS-12`, `SSIS-12345`, and `XSSIS-123` do not. Titles are NFKC
  normalized first, so full-width letters, digits, and hyphens match too. The bundled prefixes
  come from MDCx's DMM series routing table and Chinese-subtitle code table, the OpenAver and
  darkeye maker prefix tables, the webtor and dhtsearch adult-content filters, and the
  popularity-ranked dan211 prefix list (only entries confirmed by the DMM series table or subtitle
  table). The long tail of rarely released DMM series, out of about 11,000, and single-letter
  prefixes are left out to limit collisions with ordinary abbreviations. The 167 prefixes most
  likely to collide with ordinary titles are marked as prone to false positives: two-letter
  prefixes (such as DV and BF), months and weekdays (such as NOV and WED), currencies and common
  technical abbreviations (such as BTC, DPI, PMS, MFC, and SCP), and ordinary English words (such
  as STAR, LOVE, and REAL). JUL, a major Madonna label, stays strict even though it is also a
  month abbreviation. Strict prefixes can still collide with ordinary content, such as dates like
  `Jul 2024` or `SSIS 2019` for SQL Server Integration Services; exemption keywords can suppress
  such matches.
  Sources and licenses are listed in `assets/keyword-lists/NOTICE.md`.
- Remembered window titles: when explicit image detection closes an application, the Service
  remembers that window's title (the page title in browsers) and canonical host; the same
  application showing the same title again is closed on sight. A title that is only the
  program's own name (its executable file name, or the file description or product name in its
  version resource, ignoring case, width, whitespace and punctuation) is not remembered, since that
  would close the program every time it opens; the Agent makes this check from the version
  resource, and the Service independently excludes the executable file name. Each title is
  deleted automatically 5 hours after it was last remembered: it stops closing windows and leaves
  the console list. The console's Content
  Recognition page lists remembered titles with why each was remembered (image risk score and the threshold at the time; titles from v0.2.6 or earlier show "not recorded"), deletes them, and can switch the behavior off. A misjudged title can be marked **Misjudged**: it is forgotten and never remembered again, though a window closed by a later misjudgment is still closed. Misjudged titles are listed separately, encrypted like remembered titles, and can be remembered again.
- Temporary allowances, remaining usage time, and cooldown periods.
- Corrections for screen locking, sleep, time-zone changes, and daylight saving time.
- Policy priority and conflict explanations.

Recommended priority:

```text
Device-enforced policy > Emergency-disable policy > Schedule block > App blocklist
                       > Temporary allowance > App allowlist > Allow by default
```

For browser content enforcement, the more specific precedence is `website allowlist > website
blocklist > application allow > title keyword > image threshold`. Domain rules include subdomains
but not sibling domains. Console-managed application rules are enforced by the Service. They match only the program file
name (`.exe`, case-insensitive), so a rule still applies after the program is moved or copied
elsewhere. New rules from the console (typed, picked from installed applications, batch-added,
one-click allowed, or added from evidence) record only the file name, rules saved with a full path
by earlier builds match by their file name, and application category members resolve by file name
too. An "allow" application is never closed by image or
title enforcement — except on a blocklisted site — and an "always block" application is closed
whenever its foreground window is observed.

Policy evaluation returns a structured result rather than directly performing system operations:

```rust
Decision {
    action: Allow | Warn | CloseGracefully | Terminate | BlockNetwork,
    reason: ReasonCode,
    policy_id: String,
    expires_at: Option<Timestamp>,
}
```

### AI Detection

- ONNX Runtime with local CPU/GPU inference.
- The same model, labels, normalization parameters, and thresholds are used on both platforms.
- Each display maintains an independent sliding window.
- Bounded frame preparation is capped at 4 frames per second and image inference at 2 frames per second, avoiding unbounded capture-callback work while keeping preparation admission latency within 250 ms.
- Before inference, images are resized and very small regions are blurred to reduce false positives from text and avatars.
- Motion focus: the whole-frame inference shrinks the full display into the 224×224 model input, so a video covering a quarter of the screen ends up a small patch among unrelated page content and its score is diluted. Every image inference therefore also compares the prepared frame (long edge at most 640 px) with the previous one on an 8 px grid. A cell moves when its mean luma changed by at least 4 in at least 2 of its last 16 samples. Moving cells are grown by one cell and grouped; a group is classified separately, cropped with a one-cell margin, when its moving cells are at least 64 px on the short edge at the display's native resolution and span at least 2 cells of the prepared frame, are at most 4:1, at most half of the frame, and fill at least half of their bounds. This rejects avatars, cursor trails, tickers, and full-screen video that the whole-frame inference already sees. When a crop is shorter than 224 px (the model input) in the prepared frame, such as a player window shrunk to 202×115, the Agent copies just that region from the native-resolution capture texture the frame came from, which is still on the GPU, downscales it only if its long edge exceeds 640 px, and enlarges it to the model input from there, instead of blowing up a few dozen prepared-frame pixels into a blur. If that read fails, the prepared-frame crop is used. At most the 2 largest groups are classified per frame, and the highest score among the whole frame and its crops is used for enforcement and evidence (the evidence image is still the whole frame). Static content gets no crop. The motion grid holds only per-cell luma in zeroized memory and is never logged or sent.
- Video and still images use the same continuous-frame state machine.

Suggested decision rules:

```text
score >= 0.95                               → Enforce immediately
At least 3 frames with score >= 0.82        → Enforce
within the last 5 seconds
At least 5 frames with score >= 0.70        → Warn or enforce
within the last 8 seconds
Below threshold continuously for 10 seconds → Clear risk state
```

Thresholds must be updatable through signed configuration. After a model match, first identify the foreground window on that display and its owning PID/Bundle ID, and then act on the source application to avoid terminating unrelated browsers or background processes.

The image risk score is `porn + w × hentai + 0.35 × sexy`. `hentai` counts fully (`w = 1`) only when its probability is at least 0.95 or `porn` is at least as likely; otherwise `w = 0.5`. Dark, text-heavy screen UI such as GitHub pages is often misread by the model as line-art hentai, and this rule keeps those frames below the enforcement threshold.

Some pages of text, such as Word documents, code, and chats, are misread with a `hentai` probability above 0.95. On the desktop, a score that rests on such a result is therefore checked against the pictures in the frame (`infer_confirmed`). The prepared frame is searched for picture regions: 8 px cells with at most 25% of their pixels in one of the frame's flat background tones, joined into areas of at least 48 px on the short edge. Text, documents, and flat-colored interface have none, in light and dark themes alike. Up to 2 regions are cropped and classified on their own, and `hentai` counts fully only when one of them reaches `porn + hentai ≥ 0.5`; otherwise `w = 0.5`. Only frames that would otherwise be enforced cost these extra inferences.

In the current Windows test build, saving the console risk threshold also updates the immediate-enforcement threshold, including migration of previously saved mismatched values. Disabling image recognition stops image classifier work and prevents image evidence or disposition events.

### Data and Encryption

- SQLite uses WAL mode.
- Configuration, policies, and audit logs use versioned schemas.
- Administrator passwords are stored only as Argon2id hashes and must never be stored reversibly.
- Database keys are wrapped by Windows DPAPI or macOS Keychain.
- IPC keys are generated during initial installation and stored in the system credential store.
- Update packages, models, and policies are all verified with Ed25519 signatures.

By default, only the following are recorded:

- Time, device, user, and display number.
- Application identifier, publisher, and enforcement result.
- Model version, risk level, and normalized score.
- Policy ID, reason code, and component health status.

By default, screen captures, window contents, full URLs, user input, and dynamically generated site certificates are not recorded. The Windows Agent processes the active window title and browser address transiently in memory, sends only the canonical host plus a bounded title to the local Service for independent policy validation, and never persists either value in audit or evidence records. The one exception is the remembered-title feature (on by default): after explicit image detection successfully closes an application, the Service stores that window's title, canonical host, and executable path so it can close the same page again. They are encrypted with AES-256-GCM, under a key derived from the DPAPI-protected evidence key, inside the Service's ACL-protected SQLite database (`C:\ProgramData\Karma\service-state.db`). Each title is deleted 5 hours after it was last remembered, and at most 5,000 are kept, oldest first out. The Agent receives only 128-bit digests, never the titles themselves. The administrator can search and review them in the console; deleting a single title needs only the administrator session, while marking a title as misjudged or disabling the feature requires the super password when configured. Titles never enter the audit log.

## Screen Capture

### Windows

- Use `EnumDisplayMonitors` to enumerate all active displays.
- Use `IGraphicsCaptureItemInterop::CreateForMonitor` to create a `Windows.Graphics.Capture` session for each `HMONITOR`.
- Run one `KarmaAgent` per signed-in session and listen for display connection, disconnection, resolution, scaling, rotation, and HDR changes.
- Use D3D11 textures for GPU scaling and avoid full-size GPU-to-CPU copies whenever possible.
- If WGC is unavailable, fall back to DXGI Desktop Duplication, but record the fallback event.
- Capture is not guaranteed on the lock screen, the UAC secure desktop, or DRM-protected content.

The current repository implements Windows frame input, image-inference and OCR-inference slicing, foreground-window title observation, browser address-bar host discovery, as well as the Windows Service, authenticated IPC, policy persistence, Agent watchdog, health heartbeat, identity-bound enforcement executor, and a DPAPI + AES-GCM evidence store. The Agent polls the active window in a dedicated apartment, evaluates context locally, and sends a bounded matching observation to the Service; the Service independently reapplies allowlist, blocklist, and multilingual title policy before authorizing a process-identity-bound close. Image observations also carry only the canonical browser host so an allowlisted site cannot be closed by a high image score. When “Save event evidence” is enabled, only image-inference frames that reach the immediate-enforcement threshold are encoded by the Agent and submitted to the Service for encrypted storage; the Service revalidates both policy and threshold. The Agent loads image and OCR models from a verified local manifest and does not emit recognized text, scores, titles, URLs, or screen content to logs. Continuous-frame risk fusion is still not connected.

Service state (administrator password hash, policy, up to 50,000 audit entries, evidence metadata, repeat-offender bans, and remembered titles) lives in a transactional SQLite database (WAL, `synchronous=FULL`, `secure_delete`). Every change commits atomically, so a crash or power loss cannot leave a half-written state file. Builds before v0.2.3 stored a JSON file; it is imported automatically on first start, in the same transaction that initializes the database, and kept as `service-state.json.migrated`. Downgrading to an earlier build is not supported: it would no longer find its JSON file and would start with first-time setup.

On Windows, browser host discovery reads the address bar through UI Automation for every known
browser (`KNOWN_BROWSER_EXECUTABLES`: Chrome, Edge, Firefox, Brave, Opera/Opera GX, Vivaldi, Arc,
360, QQ, Sogou, Quark, and others) and for every application rule in the “Browser” category, the
same set the browser blocking schedule uses. When a title keyword or remembered title would close a
browser whose address bar could not be read, the Agent reads it up to three more times, 250 ms
apart, before acting, so a momentary gap (an address bar being edited or not yet exposed) does not
override an allowlisted site. Rules are domain-level (including subdomains), not path-level. If a
browser hides or does not expose its address bar to accessibility, Karma cannot identify an
allowlisted or blocklisted host for that window; title and image rules continue to work.

The management UI is located at [`apps/karma-ui/`](apps/karma-ui/). Windows builds connect to `KarmaService` through a native named pipe that supports concurrent clients. Administrator passwords, sessions, live Agent/display status, policy revisions, and evidence viewing are all controlled by the Service. The Event Evidence page shows each item's local capture date and time, newest first, and can be filtered by a start/end date-time range. System Settings can change the administrator password after re-verifying the current one, and can export the current policy to a JSON backup file or import a previously exported backup for review and restore; import validates the backup schema and policy before anything reaches the console. Service sessions are held in memory only: if `KarmaService` is stopped and started again, the console detects the invalid session and returns to the unlock screen, and unlocking once more restores the connection instead of leaving a permanent "service not connected" status. If the connection fails, the GUI shows an explicit Service connection error instead of presenting an unknown authentication state as a password-unlock screen. Non-Windows development builds continue to use an isolated local backend.

Tests on a macOS development machine and cross-compilation for `x86_64-pc-windows-msvc` prove only that the portable algorithms, Rust type constraints, and Windows API signatures are correct. GPU driver behavior, actual frame colors, resource cleanup, and multi-display performance must be verified on Windows 10 22H2/Windows 11 according to the [Windows Frame Pipeline Hardware Acceptance Checklist](docs/windows-frame-pipeline-acceptance.md) and [Windows ONNX Hardware Acceptance Checklist](docs/windows-onnx-acceptance.md). Runtime acceptance is not considered complete until this evidence has been recorded.

### macOS

- Use `SCShareableContent` to enumerate `SCDisplay` instances.
- Create an independent `SCStream` for each display, with output sent to a serial capture queue.
- Listen for display-configuration changes and rebuild the corresponding stream.
- Explicitly request Screen Recording permission on first launch. If the permission is revoked, enter a fail-safe state and notify the guardian.
- Do not attempt to bypass TCC, system capture indicators, or protected-content restrictions.

### Frame Attribution

The capture agent keeps the following information synchronized:

- Current foreground window and PID.
- Intersection area between each window and display.
- Full-screen applications and picture-in-picture windows.
- Multi-window browser scenarios.

A matched frame is attributed preferentially to the foreground window covering the largest area of that display. When reliable attribution is impossible, show a warning and apply a temporary overlay instead of directly terminating multiple candidate processes.

## Application Control

Application control borrows the idea of “continuous process monitoring, immediate termination, and service-driven restart” from Zhan Chi Niao, while using supported, signable, and auditable system interfaces.

### Enforcement Escalation

```text
1. Block new network connections
2. Send a graceful-close request to the window
3. Wait 2 seconds and check again
4. Terminate the confirmed target process
5. Prevent the same application from restarting during the cooldown period
6. Record the event and notify the management interface
```

After a browser match, the corresponding browser process group is closed by default. For browsers with multiple profiles, the implementation should identify the process owning the window whenever possible. Media players, image viewers, and games can be handled directly by their main processes.

Repeat-offender cooldown (implemented on Windows): once the same executable is closed 5 times within 20 minutes, it is banned for two hours. The window, closure count, and ban length are configurable on the console's Application Control page (1–1440 minutes, 2–20 closures, and a 1–10080-minute ban, i.e. up to 7 days). Shortening the ban weakens protection and requires the super password when one is set; policies saved before v0.4.0 have no `banMinutes` field and use the 120-minute default. A new length applies only to bans established afterwards; active bans keep their original end time. Every successful closure counts, whether triggered by images, titles, URL rules, or remembered titles. During the ban, any foreground observation of that executable is terminated immediately with no grace period, superseding website allow rules and application allow rules. The Service publishes active bans and remembered titles to the Agent, which refreshes them right after each closure and with every heartbeat (about 10 seconds), so a relaunched program is closed even when its window shows nothing objectionable. Enforcement kills during a ban do not extend it. The ban is persisted in the service state, survives service restarts and reboots, is listed on the Application Control page, and is recorded in the audit log as `repeat_offender_banned`; turning protection off (`protectionEnabled`) suspends enforcement.

Every closure is also written to the audit log as `application_disposition`, with the normalized executable, the reason (`image` with its risk score and threshold, `remembered_title`, `blocked_website`, `title_keyword` with the matched keyword, `blocked_application`, or `repeat_offender_ban` for kills during a ban), and the outcome. Only image closures can produce evidence, so the audit log is where closures by other rules can be traced. The console's Audit Log page lists the newest 500 entries and can be filtered to application closures; each active ban on the Application Control page summarizes the reasons of the closures that established it. Audit details never contain window titles or URLs; the matched keyword comes from the keyword list and is recorded in its normalized form (NFKC, lowercase) and masked: its last Chinese character or Japanese kana, or otherwise its last two letters or digits, become `*`, but the first letter or digit stays unless it is the only one, as in `赌球直*` or `ss**`. The console shows it after the closure reason; entries written before this change have no keyword and show the reason alone. Builds up to v0.3.9 kept audit entries but had no interface to read them, so the page stayed empty; their closure entries show the reason as not recorded.

### Windows Application Control

Basic mode:

- Monitor new processes using ETW/WMI/Win32 process events.
- Verify the executable path, signing publisher, and parent process.
- Use `WM_CLOSE` for graceful shutdown.
- After a timeout, `KarmaService` uses a restricted handle to call `TerminateProcess`.
- The service maintains a cooldown table and acts again if an application restarts.

Hardened mode:

- Use AppLocker or WDAC to enforce application-control policies during blocked periods.
- Use the WFP ALE layer to block network connections by application identity.
- If basic mode cannot meet self-protection goals, develop a minimal EV-signed driver. The driver is responsible only for process-handle protection and event notification; it must not contain AI, configuration, or UI logic.
- Global DLL injection and unrestricted keyboard hooks are prohibited.

### macOS Application Control

Basic mode:

- Use `NSWorkspace` to obtain running applications and launch/termination notifications.
- Use `NSRunningApplication.terminate()` for graceful shutdown.
- After a timeout, the privileged executor sends a controlled termination signal.

Hardened mode:

- Subscribe to Endpoint Security `AUTH_EXEC` events and allow or deny execution according to locally cached policies before the process actually runs.
- Subscribe to relevant signal events and audit attempts to terminate Karma components.
- Authorization callbacks must not access SQLite, the network, or ONNX. All evaluable policies are precompiled into read-only in-memory snapshots to ensure a response before the system deadline.
- If Apple has not approved the Endpoint Security entitlement, the product must degrade gracefully and clearly display the capability difference.

## Exit Prevention and Self-Protection

### Level 1: Password Protection

- The administrator session controls routine settings; weakening protection requires the configured super password. Uninstall uses super-password authorization or the delayed administrator window (see the [README](README.en.md#uninstalling)).
- Closing the UI only hides the management interface; it does not stop the Agent or Service.
- Consecutive failures trigger exponential backoff and an audit event.
- A forgotten super password uses the audited 72-hour delayed uninstall route (see the [README](README.en.md#forgotten-super-password)). Separate one-time recovery codes are not implemented.

### Level 2: Service Protection and Automatic Recovery

- Windows Service/LaunchDaemon starts automatically at boot.
- Service and Agent exchange bidirectional heartbeats, and the system service recovers either component after an abnormal exit.
- The service accepts commands only from signed clients over authenticated local IPC.
- The installation directory is owned by `SYSTEM/root` and administrators, is read-only to ordinary users, and must not use permissions such as `Everyone: FullControl`.
- The service-control ACL does not grant ordinary users permission to stop, modify, or delete the service.
- Component signatures and hashes are verified at startup. On failure, the system enters a fail-safe state and notifies the management interface.
- Native operating-system recovery mechanisms are used instead of having two user-space processes restart each other indefinitely.

### Level 3: Device Management

Windows:

- Standard users do not possess administrator credentials.
- MDM deploys the service, WFP, WDAC/AppLocker, and uninstall restrictions.
- BitLocker, tamper-resistant boot policies, and Secure Boot remain enabled.

macOS:

- Standard users do not possess administrator credentials.
- MDM deploys PPPC, System Extension, Network Extension, and non-removable application policies.
- FileVault and System Integrity Protection remain enabled.

## Network Schedule Control

Network control governs only which applications may access the network and when. Pornographic-content detection remains the responsibility of the on-screen AI.

Current status: the console's Blocking Schedules page configures any number of time blocks for each day from Monday to Sunday (blocks may cross midnight), with an action and targets per rule. The action blocks network access (`block_network`, the default) or running (`block_launch`). The targets are one or more application categories (the browser category always includes common browsers; the others consist of the enabled application rules assigned under Applications → Application types), selected applications, or all networked applications (network blocking only). The Service resolves categories to executable sets when it reads the policy, so moving an application out of a blocked category is detected as a weakening. Single-range rules and the browser target saved by earlier builds are migrated automatically and enforced the same way. `KarmaService` validates every schedule, evaluates it in the real-life time zone (see Time zone settings below), reports whether a block is active and when it ends, and records the start and end of each restricted period in the audit log. During a block, network access can be restored early only from the console by entering the super password again (the administrator password if none is configured); the restore lasts until the current block ends, is persisted across Service restarts, and is audited. On Windows, the service now applies `ServiceCore::network_enforcement` through persistent WFP filters immediately on startup and every 60 seconds afterward. Schedule changes, policy changes, and early restore take effect at the next poll (up to about 60 seconds). Launch blocking runs on its own service thread: every 2 seconds it reads the current restriction, prefilters a process snapshot by file name, reads the full image path from the same process handle, and calls `TerminateProcess` only after confirming a match. Programs inside the Windows directory (`GetSystemWindowsDirectoryW`) or Karma's install directory are never terminated. Each executable is audited once per blocked period as `schedule_launch_blocked` (outcome `terminated` or `failed`, with only the image path as detail). Lifting a block early lifts both network and launch blocking. Windows hardware acceptance is pending; see [the network enforcement checklist](docs/windows-network-enforcement-acceptance.md).

### Windows

- Persistent WFP filters cover IPv4/IPv6 ALE connect and receive/accept, without restricting the protocol. Browser and selected-application rules match executable names, trailing path components, or full application identities, including programs launched after the rules are installed. These rules apply across users.
- Each update atomically replaces only Karma-owned filters. Failures retain the previous set, retry at the next 60-second poll, and record failure/recovery transitions in the audit log.
- All-network blocking preserves exact Karma installation paths and core Windows network infrastructure (`System`, `ntoskrnl.exe`, `svchost.exe`, `lsass.exe`, `services.exe`, and `wininit.exe` under the system directory). It does not exempt arbitrary applications by name or the whole Windows directory.
- A service crash retains the last committed rules. Startup reconciles them against the current schedule; normal stop and password-authorized uninstall remove them. An elevated `KarmaService.exe --clear-network-filters` command removes only Karma WFP objects for recovery. Do not run recovery while the service is enforcing a schedule.
- New connections and existing ALE flows are subject to WFP authorization/reauthorization. Hardware testing must verify TCP, UDP/QUIC, IPv6, existing streams, and VPN/proxy coexistence; proxy/service-hosted traffic can inherit the intermediary process identity.

### macOS

- Use a Network Extension Content Filter or DNS Proxy.
- Block connections by application and policy; DNS is used only for domain-level categorization.
- Do not enforce control by editing `/etc/hosts` or repeatedly switching the system proxy.

A browser extension can serve as an optional enhancement for full-URL categorization and friendly block pages, but it cannot be the only security boundary.

### Time zone settings

The policy field `timeZone.realUtcOffsetMinutes` holds the real-life time zone set by the super administrator, in minutes east of UTC (UTC+8 is `480`, UTC−5 is `-300`). It must be a whole quarter hour from −720 to 840; `null` or a missing field means it has not been set. `karma-policy::TimeZonePolicy` validates it, and both `PutPolicy` and backup import reject invalid values. `ServiceCore` computes the minute of the week with the real-life offset when one is set, otherwise with the current Windows system time zone (`chrono::Local`). Blocking and launch-blocking schedules are therefore always evaluated in the real-life time zone, and changing the Windows time zone does not move them. Setting, changing, or clearing the real-life time zone is reported by `policy_weakenings` as `TimeZoneChanged`: once a super password exists it must be verified, and a `time_zone_changed` audit entry records the offsets before and after. `GetStatus` reports the system, real-life, and effective offsets in its `time_zone` field. The console's Time Zone Settings page shows all three and formats audit, evidence, ban, uninstall-window, and update times in the effective zone (shifting by the UTC offset and formatting with `timeZone: "UTC"`, independent of the webview's own zone); the evidence time filter is parsed in the same zone. The real-life time zone is a fixed UTC offset and does not follow daylight saving time automatically.

## IPC and Privilege Boundaries

The unified IPC protocol uses length-prefixed messages and a version field:

```text
UI       → Core/Service: Read status; submit authenticated policy changes
Agent    → Core        : Frame-inference requests and window-attribution data
Core     → Service     : Structured Decision; never an arbitrary command
Service  → Agent       : Health checks, capture configuration, and policy snapshot version
```

Security requirements:

- Windows uses named pipes with explicit DACLs.
- macOS uses XPC and verifies the Team ID, Bundle ID, and code-signing requirement.
- The server does not accept generic commands such as “execute an arbitrary path” or “terminate an arbitrary PID.”
- Every PID operation must also verify the process start time, signature, and application identity to prevent PID-reuse attacks.
- IPC includes a nonce, timestamp, and session key, and rejects replays.

## Fail-Safe Behavior

| Failure | Default behavior |
|---|---|
| AI model fails to load | Stop pornography detection, retain time and application policies, and continue alerting |
| Capture fails on one display | Rebuild that display's stream without affecting other displays |
| Agent crashes | Service restarts the Agent; repeated failures in a short period trigger rate-limited recovery |
| Service crashes | Operating-system service recovery restarts it; the network retains the last policy |
| Policy database is corrupted | Use the latest signed snapshot and enter read-only mode |
| System time changes abruptly | Verify with a monotonic clock and recalculate time policies |
| IPC authentication fails | Reject the request and record a security event |
| Permission is revoked | Display a non-dismissible alert; notify the management interface on managed devices |

## Installation, Signing, and Updates

### Windows

- Use MSI to install the Service, Agent, UI, and optional driver.
- Sign every EXE, DLL, MSI, and driver with a trusted code-signing certificate.
- Configure the service SID, directory ACLs, named-pipe DACLs, and recovery policy during installation.
- Uninstallation requires UAC and super-password or delayed administrator authorization; in MDM mode, the device policy determines whether removal is permitted.
- In the current test builds, the service queries the release lists of GitHub (`csbuddhist/Karma`) and its Gitee mirror (`karmakarma/Karma`) every 6 hours (first one minute after startup), accepting only `Karma-windows-x64-test-v<version>.zip` at each fixed repository's download URL. The newest version across both wins; the same version is downloaded from GitHub first and from Gitee if the download or verification fails. Gitee limits a repository's attachments to about 1 GB, so the mirror keeps the installers of only the newest two Windows and the newest two Android versions, and older ones are available from GitHub alone: before uploading, the sync workflow deletes old attachments from Gitee, and only those GitHub still offers with the same name and size. Gitee's API omits asset sizes, so its downloads are bounded only by the 512 MiB cap. Whatever the source, packages must pass the Ed25519 manifest signature, per-file hashes, and the strictly-newer version check.

### macOS

- Distribute signed `.app`/`.pkg` packages and complete Apple notarization.
- On first run, guide the user through Screen Recording, System Extension, and Network Extension permissions.
- In MDM environments, preapprove allowed capabilities through PPPC and System Extension payloads.
- The updater verifies the Team ID, designated requirement, and update-package signature.

The update process uses A/B component directories: download, verify the signature, run preflight checks, switch versions, and confirm health. Automatically roll back on failure. Database migration must support forward recovery and must never erase configuration after a failed update.

## Tradeoffs Compared with Zhan Chi Niao

Ideas retained:

- Separate the system service from the signed-in session agent.
- Monitor processes in real time and act when a policy matches.
- Let the service recover core components.
- Run model inference locally instead of uploading screen content to the cloud.
- Evaluate schedules and application allowlists/blocklists through one policy system.

Explicitly not adopted:

- Self-signed root certificates and a global HTTPS man-in-the-middle proxy.
- Saving complete screens unencrypted to disk every few minutes.
- Unsigned core programs and installation directories writable by ordinary users.
- Global DLL injection, hidden files, and excessive keyboard hooks.
- Coupling passwords, AI, networking, UI, and self-protection into a monolithic process.

## Android Client

The full design is in the [Android technical plan](docs/android-technical-plan.md) (Chinese); this section summarizes what is implemented.

**Division of work.** Kotlin captures, preprocesses, runs ONNX inference, and calls every Android API. Rust (`crates/karma-mobile-ffi`, built by cargo-ndk into `libkarma_mobile_ffi.so`, with UniFFI-generated Kotlin bindings loaded through JNA) fuses risk, applies the policy and cooldowns, checks the administrator password, and keeps the audit trail. Only classifier probabilities (the whole frame's and those of at most two focus crops) and the foreground context (package, title, address-bar host, secure-window flag, time) cross the boundary, never pixels. Every call carries its own timestamp; `tests/core_lifecycle.rs` checks that one score sequence yields exactly the decisions of the desktop `RiskState`.

**Decision order.** Protection off → exempt system packages (Karma, system UI, dialers, permission controller, installers) → repeat closure during a cooldown → "always block" apps → per-app daily windows (`android.appSchedules`: one package per rule, `mode` `allow` (usable only inside `windows`) or `block` (closed inside `windows`), each window a local `HH:MM` start and end where an end not after the start crosses midnight; at most 64 rules of 8 windows, and a malformed rule rejects the whole policy; a closure's cooldown ends no later than the minute its closed period ends, so allowed windows begin on time; the accessibility service re-evaluates the foreground app every 15 s without a screenshot, so an app left open closes within 15 s of its blocked time) → schedules (the desktop `schedules`; Android has no network filter yet, so both network and launch restrictions close the app, and `all_network` is not enforced on Android) → address-bar websites and title keywords (the desktop `context_enforcement`) → allowed apps/websites skip image recognition → secure browser windows close by default → image recognition (`ViddexaRiskMapper` + `RiskState`: 950 immediate, 3 frames ≥ 820 within 5 s). Built-in Android browser and video package names are injected as `content_only` rules in the `browser` and `player` categories, so desktop categories, schedules, and website rules apply to Android packages unchanged.

**Capture.** `AccessibilityService.takeScreenshot()` (API 30+) replaces MediaProjection, which needs consent for every session. `FramePacer`: exempt, allowed, and blocked apps are not captured; video apps are sampled at 1 fps; other apps at most 2 fps after content events, every 2 s on still screens, paused after 30 s without events; while frames show motion they are sampled at 1 fps and never pause, because a video playing inside a page sends no accessibility events. The hardware buffer is copied once into a reused pixel array and released; `Preprocessor` reproduces the desktop's two scaling steps bit for bit (640 px longest-edge integer bilinear, then 224×224 float bilinear), and a JVM test checks it against golden values from the desktop pipeline. A display screenshot draws `FLAG_SECURE` windows (such as Chrome Incognito tabs) black instead of failing, so a browser frame whose sampled rows are at least 85% pure black is checked again: Android 14+ takes a screenshot of the active window, which reports a secure window, and older versions require three such frames in a row. The confirmed window is passed to the core as a secure window. Motion focus is ported from the desktop: `MotionRegionTracker` (same 8 px grid and thresholds) runs on the prepared frame, each moving region (at most 2) is copied from the full-resolution screenshot and classified on its own, and `observe_focused_frame` keeps the riskiest of the whole frame and its crops. This catches a video in an in-page player that covers a quarter of a portrait screen. A paused or buffering video does not move and gets no motion crop. Pictures without color, whether on a grayscale screen or black-and-white themselves, are also classified on their own, moving or not: `PictureRegions` (ported from the desktop `picture_regions`) finds at most 2 picture regions whose pixels are at least 98% gray, and each is cropped from the full-resolution screenshot. When a crop looks risky, it is classified again mirrored and in a warm tone, and the average of both results counts, which reduces false positives on harmless photos of people.

**Title.** Browsers report only their own name as the window title and in window events (Chrome: `Chrome`), so `TitleExtractor` reads the document title from the web-content root node (`android.webkit.WebView`, which Chromium browsers and WebViews label with the page title) on every check and puts it before the window title. Page text below that node is not read.

**Enforcement.** Close = `GLOBAL_ACTION_HOME` + a full-screen `TYPE_ACCESSIBILITY_OVERLAY` (reason, cooldown countdown, administrator unlock; tapping OK disables the button and closes the overlay after a 10-second countdown, and an untouched overlay closes after 30 s) + `killBackgroundProcesses` after 1.5 s; `Terminate` under Device Owner also calls `setPackagesSuspended` until the cooldown ends. Cooldowns are persisted and survive restarts.

**Storage.** The core state (password hash, recovery-code hashes, rate limit, policy, cooldowns, up to 2,000 audit events) is one AES-256-GCM sealed JSON file replaced atomically. Its random 32-byte data key is wrapped by a non-exportable Android Keystore AES key and stored in `noBackupFilesDir`; the Keystore key does not require an unlocked device, so monitoring continues on the lock screen. Backup and device transfer are disabled. Audit events record kind, outcome, package, action, and reason only — never titles, URLs, or scores.

**Detected images.** When a frame causes a new closure for an image reason (`IMAGE_IMMEDIATE`, `IMAGE_REPEATED`, `OCR_IMAGE_COMBINED`; repeats during a cooldown do not count), the worker thread first hands the closure to the main thread, then scales the whole frame still in the pixel buffer (not a focus crop) to at most 1600 px on the long edge and encodes it as a quality-85 JPEG before the buffer is cleared. `EvidenceStore` seals it with a separate 32-byte evidence key (wrapped by the Keystore like the state key, stored as `evidence-key.v1.bin`): `KEV1` | 12-byte nonce | AES-256-GCM ciphertext, with the magic as associated data. The plaintext holds the capture time, risk score, reason, package, and JPEG, so the file name `<ms>-<16 random hex>.kev` reveals only when it was saved. Files are written with `AtomicFile` to `noBackupFilesDir/evidence`, at most 500 files and 200 MiB, oldest deleted first. Every save is audited as `platform:evidence` (`saved` / `failed`). Administrator → Detected images can turn saving off (`privileged:disable_evidence`), delete everything (`privileged:delete_evidence`), or export: even inside an unlocked administrator area, exporting requires the administrator password again (rate-limited like sign-in), then calls `authorize_privileged("export_evidence")` with a fresh session that is ended at once, and writes a ZIP through the system file picker (`CreateDocument`): one JPEG per item named by local time and package, plus `index.csv` (file, time with offset, package, reason, risk percent). Opening the picker stops the activity and locks the administrator area, so the always-present root screen receives its result, and `EvidenceExport` keeps the authorization in memory only, for one result within 5 minutes; when it has expired or writing fails, the document the picker created is deleted. Files that fail authentication are skipped and counted; the result is audited as `platform:evidence_export`. The ZIP is not encrypted, and the UI says so before exporting.

**Settings backup.** A settings file holds only the policy document and is sealed by the Rust core: `KARMASET` | version | 16-byte salt | 12-byte nonce | AES-256-GCM ciphertext, with the header as associated data. Key = Argon2id (the password hash's parameters) of (administrator password, salt). The core never stores the password; it derives the current password's export key (random salt) whenever the password is set or changed and keeps it in the sealed state beside the password hash, and states from before this feature gain it at the administrator's next sign-in. Exporting therefore needs no password. Importing accepts a file only when its salt matches the current export key and it authenticates, so any change is rejected. A file from another phone or an earlier password first requires this phone's administrator password (rate-limited like every sign-in), then is opened with a key derived from the password it was exported with. An imported policy is compiled and validated exactly like a manual save before it applies; exports and imports (success, rejected, other password) are audited.

**Language.** Status → Language (and the first-run setup page) chooses Follow the system, English, or Simplified Chinese without a password, since it changes only how Karma reads. On Android 13+ `AppLanguage` stores the choice as the system per-app locale (`LocaleManager`, with a generated `localeConfig`), so it applies to the whole process and matches App info → Language; `KarmaApp.onConfigurationChanged` then renames the notification channels and refreshes the status notification. Android 11–12 have no per-app locale, so the choice is kept in Karma's preferences: activities wrap their base context with it, and services, the block overlay, notifications, and the device-admin warning read their strings through `AppLanguage.localized`. The settings guard matches Karma's accessibility-service label in every shipped language, because system settings show it in the system language, not Karma's.

**Tamper resistance.** L1: device admin makes Android refuse to uninstall until it is deactivated; the settings guard presses Back twice and asks for the password whenever a system settings, vendor security-center, or installer window shows Karma's name, and a correct password opens a 10-minute maintenance window (memory only, so a restart re-arms it); a foreground service keeps a status notification; WorkManager checks every 15 minutes and alerts when accessibility or device admin was turned off. L2 Device Owner: uninstall blocked, `DISALLOW_SAFE_BOOT`, `DISALLOW_FACTORY_RESET`, `DISALLOW_ADD_USER`, `DISALLOW_DEBUGGING_FEATURES`, `DISALLOW_APPS_CONTROL`, and only Karma may use third-party accessibility. "Prepare uninstall" needs administrator authorization and lifts every restriction and the device admin.

**Updates.** `UpdateWorker` runs twice a day on an unmetered network (and on demand from Status → Updates on any network; that button needs no administrator password because only a higher version with the same signing certificates is ever installed, and repeated taps do not restart a running download. Allowing installs and turning automatic updates off stay under Administrator → Updates). Release selection lives in the Rust core (`crates/karma-mobile-ffi/src/update.rs`): it accepts only the newest non-draft `android-vX.Y.Z` release newer than the installed version whose `Karma-android-vX.Y.Z.apk` and `SHA256SUMS-android-vX.Y.Z.txt` sit at the fixed release-download URLs of GitHub `csbuddhist/Karma` or its Gitee mirror `karmakarma/Karma`; candidates are ordered newest first and GitHub before Gitee, so a version missing or failing on one falls back to the other. Kotlin downloads over HTTPS only (release list ≤ 4 MiB, checksum file ≤ 4 KiB, APK ≤ 256 MiB or exactly the announced size) into `noBackupFilesDir/updates`, then requires the SHA-256 listed in the checksum file, Karma's package name, a higher version code, and signing certificates identical to the installed app's before handing the APK to `PackageInstaller` (`USER_ACTION_NOT_REQUIRED` on Android 12+, silent under Device Owner; no package source is declared, because "downloaded file" would mark Karma as sideloaded and refuse its accessibility service after the update). When Android asks for confirmation, Karma opens it and posts a notification; for 10 minutes after committing a verified update the settings guard lets package-installer windows through (memory only; settings pages stay guarded and device admin still blocks uninstalling). Checks are serialized, downloaded APKs are deleted after `MY_PACKAGE_REPLACED`, and the audit log records only `update_check` / `update_install` outcomes. This is the only use of the `INTERNET` permission; requests carry a generic user agent and nothing about the device.

**Departures from the plan.** The plan's rusqlite store and the extraction of password logic from `karma-service-core` were not adopted: mobile uses its own sealed state file, with the desktop's Argon2 parameters, 10-character minimum, 30-second lockout after 5 failures, and 15-minute sessions. The desktop service code is unchanged.

## Technology Stack

| Layer | Technology |
|---|---|
| UI | Tauri + TypeScript |
| Shared core | Rust |
| AI | ONNX Runtime |
| Data | SQLite + DPAPI/Keychain |
| macOS integration | Swift, ScreenCaptureKit, XPC |
| macOS hardening | Endpoint Security, Network Extension, MDM |
| Windows integration | Rust/C++, Win32, WinRT, WGC |
| Windows hardening | Windows Service, WFP, WDAC/AppLocker, optional WDK driver |

C# can be used to quickly validate WGC or develop management tools, but the production Windows executor should prefer Rust/C++ to avoid an additional runtime and cross-language service boundaries. WFP callouts and kernel self-protection must also use native implementations supported by the WDK.

## Implementation Phases

### Phase 1: Verifiable MVP

- Rust policy engine, SQLite, and IPC schema.
- Windows/macOS single-display capture adapters.
- ONNX inference and continuous-frame evaluation.
- Foreground-application attribution and graceful shutdown.
- Tauri settings interface and administrator password.

### Phase 2: Multi-Display Support and Basic Persistence

- Multi-display hot-plug handling and independent state machines.
- Windows Service and macOS LaunchDaemon.
- Agent heartbeat, self-recovery, and signature verification.
- Application allowlists/blocklists, schedules, and cooldown policies.
- In-memory inference and privacy auditing.

### Phase 3: Network and Hardened Control

- Windows WFP/ALE filtering.
- macOS Network Extension.
- Endpoint Security `AUTH_EXEC`.
- WDAC/AppLocker and MDM configuration templates.
- Tests for permission revocation, offline operation, and fail-safe behavior.

### Phase 4: Production Release

- Complete Windows/macOS signing, notarization, and installers.
- Secure model and application updates with A/B rollback.
- Performance, false-positive rate, battery, and multi-user session testing.
- Accessibility, privacy notice, data export, and uninstall flow.

## Acceptance Criteria

- Every active display is captured independently, and monitoring resumes within 5 seconds after a display is connected or disconnected.
- Typical pornographic video triggers enforcement within 3 seconds of appearing, and the continuous-frame false-positive rate meets the test-set target.
- During blocked periods, an application is intercepted or handled within 500 milliseconds of launch.
- Ordinary users cannot stop the system service, change policies, or uninstall components.
- The Agent recovers within 5 seconds after an abnormal exit without entering an infinite restart storm.
- Average idle CPU usage remains below 3%; tiered budgets for active AI processing are set according to the hardware.
- Default operation for 30 days produces no raw screen files.
- No root CA is installed, and complete webpage content and user input are not recorded.
- Every management action and system enforcement event has a verifiable audit record.

## Testing Priorities

- Two and three displays, mixed DPI, rotation, HDR, sleep/wake, and Remote Desktop.
- Browser video, image viewers, media players, games, and picture-in-picture.
- Multiple signed-in users, fast user switching, screen locking, and session sign-out.
- Repeated application restarts, process-tree changes, PID reuse, and path changes after updates.
- Agent/Service termination, database corruption, model corruption, and insufficient disk space.
- Revoked macOS TCC permissions, unapproved System Extensions, and Endpoint Security timeouts.
- Coexistence of Windows WFP with VPNs, proxies, security software, and enterprise firewalls.
- False positives, false negatives, skin-tone bias, animated content, and medical and artistic contexts.
- Three threat levels: ordinary user, administrator, and MDM-managed device.
