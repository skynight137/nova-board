# IME overlay and tools panels

## Overlay host rule

Interactive panels that replace or cover the keyboard (clipboard, GIF, emoji, tools) must be attached to a dedicated overlay container inside the IME input view — never positioned with `PopupWindow.showAtLocation` from an IME anchor. IME window anchors have different tokens and bounds across editors and Android versions, so popups can silently fail to appear or steal focus and force the input method into a reattach loop. Panel lifecycle is owned by `NovaBoardService`; clear the overlay on input-session reset; size panels full-width/full-height from the keyboard view's layout parameters.

## Touch boundary rule

A modal panel is a replacement for the keyboard, not a decoration above it. Its full-size overlay container must be clickable/focusable so taps cannot reach the hidden key renderer behind it, even where child views do not cover every pixel. When anchoring replacement controls (e.g. close button) use the live source view's window coordinates rather than fixed overlay coordinates — the expandable tools row changes toolbar Y positions.

Concrete case: the tools screen's three-dot/close controls drifted apart when fixed coordinates were used, and a missing touch boundary routed taps through to the hidden keyboard.
