# Vendored browser libraries

Static files loaded by the dashboard. There is no JavaScript bundler; these builds are copied in unchanged.

## astronomy-engine

| | |
|---|---|
| Name | astronomy-engine |
| Pinned version | 2.1.19 |
| Upstream | https://github.com/cosinekitty/astronomy |
| Package | https://www.npmjs.com/package/astronomy-engine/v/2.1.19 |
| File | `astronomy.browser.min.js` (official browser build from that release) |
| Licence | MIT. Copyright (c) 2019-2023 Don Cross. The licence text is in the file header. |

The Tonight card uses this build locally in the browser. It is not loaded from a CDN, and it does not receive the visitor's coordinates.
