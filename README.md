# Tabbed PMs

WoW-style private messages for Old School RuneScape: one tab per person above the chatbox, with each
conversation shown on its own.

![Tabs above the chatbox](docs/tabs.png)

## Features

- **A tab per conversation** above the chatbox, in the same stone style as the chat buttons. A tab opens
  when you send or receive a private message, pulses while it has unread messages, and closes with its **x**
  (or a middle click). Sending a PM always switches to that player's tab.
- **Conversation view in the chatbox.** Click a tab to see only that conversation, drawn by the game
  itself so it looks exactly like the normal chat, with the game's own scrollbar. It works with the opaque
  and transparent chatbox, and in resizable and fixed mode. Click the tab again, or one of the chat
  buttons, to go back to the normal chat.
- **Tab to reply.** With a conversation open, Tab starts a private message to that player.
- **Chat icons** (ironman, hardcore, group ironman, leagues, ...) in front of names, like the game shows them.
- **Chat commands** such as `!kc` and `!lvl` show their answers in the tabs, with the same colours.
- **Right-click a player's name** in a tab or in the conversation for the game's name menu, including the
  options other plugins add there (for example Hiscore **Lookup**).
- **Tab lock**, so clicks meant for the game (in combat, say) don't open tabs: a lock stone next to the
  tabs, or tabs that only take clicks while a hotkey is held.
- **Separate window** (optional): the tabs and conversations in their own window with an All tab. Move it
  with Alt + drag, resize it with the grip in its corner, and click the open tab to minimise it to just the
  tabs. The window lets clicks through to the game, and the game's interfaces (bank, shops, ...) are never
  covered by it or by the tabs.
- **Side panel** with all your conversations, newest first: search (including the whole saved history),
  online status and world, unread counts, a list of online friends for a new message, and older messages
  on demand.
- **Saved history** per account on your own computer (`.runelite/plugin-data/tabbed-pms`), unlimited or
  capped. Nothing is sent anywhere. Turn the tabs off to only keep the history and the side panel.
- **Hover info:** hold Shift over a tab for the player's note (from the Friend Notes plugin) and Ctrl
  for their previous names. Both keys can be changed.
- Hide the game's split private chat, and choose whether PMs also show in the normal chat.
- Colours for names, message text, tab text, flashing, the hover box and the separate window.

## Screenshots

Unread messages make a tab pulse and show a count:

![Unread tab](docs/unread.png)

Right-click a name for the game's name menu, with the options other plugins add:

![Right-click menu](docs/right-click.png)

The transparent chatbox:

![Transparent chatbox](docs/transparent.png)

Fixed mode:

![Fixed mode](docs/fixed.png)

The separate window:

![Separate window](docs/window.png)

The side panel:

![Side panel](docs/side-panel.png)
