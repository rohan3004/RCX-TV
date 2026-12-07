# Performance notes (Dev A)

## ZapController (fast channel zap, non-UI)

`player/ZapController.kt` pre-resolves the stream URL of the previous and next channel
(same wrap-around as the player's zap) into `StreamUrlCache` via `JioApiClient.prefetchStreamUrl`.

- Structured: batches are children of a `SupervisorJob` under the scope you pass. A new
  `onChannelChanged` cancels the previous batch; `close()` cancels everything. No `GlobalScope`.
- At most 1 (default) or 2 resolves in flight. Starts only after the channel has played 1.5 s.
- A failed id backs off 2 s, 4 s, 8 s ... capped at 60 s; success or `onNetworkChanged()` clears it.

### Integration (3 lines, in the player; not wired yet)

```kotlin
val zap = remember { ZapController.forJio(context, scope) { settingsManager.authDataFlow.first() } }
DisposableEffect(zap) { onDispose { zap.close() } }
LaunchedEffect(playingChannel, currentIndex) { if (ready) zap.onChannelChanged(currentChannels.map { it.id }, currentIndex) }
```

This replaces the inline prefetch `LaunchedEffect` at `TvPlayerScreen.kt` ~line 876 (which is sequential,
has no backoff and polls `playbackState`). Pass ids after the language-variant mapping that block
does (`variantsFor(...)`), and call `zap.cancel()` on playback error.

Not measured: zap latency on a device. Targets are in ARCHITECTURE_PLAN 3.8.
