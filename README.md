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
next message. Drag tabs to put them in the order you like, and right-click a tab and choose **Pin** to keep it
first and open from the moment you log in.

When a friend has been logged out for more than 15 seconds, their tab's name fades to grey (a world hop is
quicker than that, so hopping doesn't count). Hover the tab for a moment to see that they're offline.

![A tab with two unread messages](docs/unread.png)

Right-click a player's name in the conversation, or their tab, for the game's name menu. Options other
plugins add to names show up here too, such as **Lookup** from the Hiscore plugin.

![The right-click menu on a name, with Lookup from the Hiscore plugin](docs/right-click.png)

Tabbed Private Messages works with the opaque and the transparent chatbox, and in both resizable and fixed mode. The
tabs always stay under the game's own interfaces, so they never cover the bank or a shop.

![The transparent chatbox](docs/transparent.png)

![Fixed mode](docs/fixed.png)

## The split window

Prefer the tabs somewhere else? Turn on the game's own **Split friends private chat** setting, and the tabs and
conversations get their own window instead, with an optional **All** tab for every message. Hold **Alt** to
see the window outlined, like RuneLite's other movable boxes, and drag to move it; drag the grip in the
bottom-right corner to resize it. Until you move it, it sits right above the chatbox with its tabs where they'd
be without split chat; once moved, it keeps its distance to the nearest corner of the game window, so it stays
clear of the chatbox when you resize RuneLite. **Alt + right-click** puts it back in its default place. Click
the open tab to minimise the window to just its tabs. After logging in it starts minimised, so old messages
only show once you click **All** or a player's tab.

Clicks on the message box go through to the game, and right-clicking a player's line gives the same options
as a name in the chatbox. The tabs can sit above or below the messages, and **Fade messages** lets the
conversation fade out from the top down after a while without PMs, like the game's split chat. Only a PM in
the conversation you're looking at brings it back, and you can choose to see just the new messages or the
whole conversation. The scrollbar is optional. With **Max lines** (8 by default) the window grows with the
messages it shows, up to that many lines, so it never stands empty above the chatbox; the grip then only
changes its width. Set it to 0 to keep the height you drag it to.

The game's own messages in the split chat area, like the system update countdown and friends logging in or
out, still show. While the window sits on top of the chatbox they sit right above it; once you move the
window elsewhere, or no tabs are open, they sit right above the chatbox. The chatbox's Private tab still lists
your PMs.

![The split window](docs/window.png)

## The side panel and history

The Tabbed Private Messages icon in the RuneLite sidebar opens a panel with all your conversations, newest first. It
shows which friends are online and on which world, and how many unread messages each conversation has. You
can search every message you've saved, load older messages, and start a new message from a list of online
friends. In a conversation, the search field finds messages in all of its saved history, **Open tab** shows it
in the tabs and **Reply (Tab)** opens the game's PM box.

Your history is saved per account on your own computer, in `.runelite/plugin-data/tabbed-pms`. Nothing is
sent anywhere. In the **History** settings you choose how long it's kept (forever, 7 days, 24 hours or not at
all) and how many messages per player, and **Delete history** under the list in the panel clears it (or **Delete this conversation** under a single
conversation). If you
only want the history and the panel,
turn off **Show PM tabs** and the chat looks exactly as the game normally shows it.

Messages from earlier sessions are shown in a colour of their own, so you can tell what's new since you logged
in (and **Display history in tabs** decides how far back the tabs go: everything, 7 days, 24 hours or just this
session), and a line with the date separates messages from different days.

![The side panel](docs/side-panel.png)

## Other plugins

- **Chat Commands:** answers to `!kc`, `!lvl`, `!pb` and the like show in the tabs too, in the same colours
  (or a colour you pick). Icons in answers, such as the item icons from **RuneProfile**'s `!rp`, are kept with
  the message and still show in later sessions.
- **Emojis:** while RuneLite's Emojis plugin is on, `:)` and friends show as emojis in the tabs and the panel.
  Turn it off and they show as typed, just like the normal chat.
- **Friend Notes:** hold **Shift** over a tab to see the note you wrote about that player. Hold **Ctrl** for
  their previous names.
- **Hiscore** and other plugins that add options to names: see the right-click menu above.

## Handy settings

- **Tab lock:** a lock stone next to the tabs (or a hotkey you hold) so clicks meant for the game, in combat
  for example, don't open tabs. While locked, clicks go straight to the game.
- **Private tab marks read:** tabs stop flashing while the game's own Private chat tab is open.
- **Show PMs in normal chat:** with split private chat off, also show private messages in the game's own chat.
- **Notify on PM:** a RuneLite notification (sound, flash, tray message) when a PM arrives while its
  conversation isn't on screen. Off by default.
- **Close idle tabs after:** close tabs without messages for a while. Off by default; pinned tabs stay.
- **All tab**, **Tabs**, **Minimized tabs**, **Fade messages**, **On new PM**, **Scrollbar**, **Max lines** and
  **Open window on send** for the split window.
- Colours for names, message text, chat command highlights, earlier sessions, tab text, the flashing, the hover
  box and the window.

## Help

Found a bug or have an idea? Open an issue on
[GitHub](https://github.com/kradoth-vegar/tabbed-pms/issues).
