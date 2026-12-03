# Architecture
70mai/Sinjet/phone -> FrameSource / YuvFrame -> latest mailbox -> AdasService -> preview, Openpilot, TLight, VehDet -> Snap -> Overlay and HudLink. Do not block capture on AI or main UI. Frame ownership/freshness must be preserved.
T1|R|25 / T1|R|- / T1|- legacy. T2|R|25|L / T2|- extended observed green arrows L/U/R; send T1 then T2; expiry and stale-camera clear. No arrow implies permission to proceed. No guessed countdown. T2 receiver compatibility requires field test.
CI builds PR into integration and app changes on task branches; publish only integration, unique versioned release. No firmware workflow changes. Stable promotion manual after QA.
