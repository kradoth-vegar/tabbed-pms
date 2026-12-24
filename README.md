# Tabbed Private Messages

Private messages with tabs, like in World of Warcraft: every player you talk to gets their own tab above the
chatbox, and clicking a tab shows just that conversation.

## Using Tabbed Private Messages

Install Tabbed Private Messages from the RuneLite Plugin Hub. The next time you send or receive a private message, a tab
for that player appears above the chatbox, in the same stone style as the chat buttons.

Click a tab to show that conversation in the chatbox. It is drawn by the game itself, so it looks just like
the normal chat, with the game's own scrollbar. Press **Tab** to reply to that player. Click the tab again,
or one of the chat buttons, to go back to the normal chat.

![Tabs above the chatbox, with a conversation open](docs/tabs.png)

When a new message arrives, its tab pulses and shows how many messages you haven't read. Sending a message
always switches to that player's tab. Close a tab with its **x** or a middle click; it opens again with the
next message.

![A tab with two unread messages](docs/unread.png)

Right-click a player's name in the conversation, or their tab, for the game's name menu. Options other
plugins add to names show up here too, such as **Lookup** from the Hiscore plugin.

![The right-click menu on a name, with Lookup from the Hiscore plugin](docs/right-click.png)

Tabbed Private Messages works with the opaque and the transparent chatbox, and in both resizable and fixed mode. The
tabs always stay under the game's own interfaces, so they never cover the bank or a shop.

![The transparent chatbox](docs/transparent.png)

![Fixed mode](docs/fixed.png)

## The split window

Prefer the tabs somewhere else? Turn on **Split window** to get the tabs and conversations in their
own window, with an **All** tab for every message. Hold **Alt** and drag to move it, and drag the grip in the
bottom-right corner to resize it. Click the open tab to minimise the window to just its tabs. Clicks on the
message box go through to the game. The tabs can sit above or below the messages, and **Fade messages**
lets the conversation fade out after a while without PMs, like the game's split chat.

![The split window](docs/window.png)

## The side panel and history

The Tabbed Private Messages icon in the RuneLite sidebar opens a panel with all your conversations, newest first. It
shows which friends are online and on which world, and how many unread messages each conversation has. You
can search every message you've saved, load older messages, and start a new message from a list of online
friends.

Your history is saved per account on your own computer, in `.runelite/plugin-data/tabbed-pms`. Nothing is
sent anywhere. Keep it unlimited or set a limit in the settings. If you only want the history and the panel,
turn off **Show PM tabs** and the chat looks exactly as the game normally shows it.

![The side panel](docs/side-panel.png)

## Other plugins

- **Chat Commands:** answers to `!kc`, `!lvl`, `!pb` and the like show in the tabs too, in the same colours.
- **Friend Notes:** hold **Shift** over a tab to see the note you wrote about that player. Hold **Ctrl** for
  their previous names.
- **Hiscore** and other plugins that add options to names: see the right-click menu above.

## Handy settings

- **Tab lock:** a lock stone next to the tabs (or a hotkey you hold) so clicks meant for the game, in combat
  for example, don't open tabs. While locked, clicks go straight to the game.
- **Private tab marks read:** tabs stop flashing while the game's own Private chat tab is open.
- **Hide split PMs** and **Show PMs in normal chat:** decide where else private messages show up.
- **Tabs**, **Minimized tabs**, **Fade messages** and **Open window on send** for the split window.
- Colours for names, message text, tab text, the flashing, the hover box and the window.

## Help

Found a bug or have an idea? Open an issue on
[GitHub](https://github.com/kradoth-vegar/tabbed-pms/issues).
