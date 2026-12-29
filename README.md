# ScryWolf

Android app that photographs a Magic: The Gathering card, reads it on-device with ML Kit, looks it up on [Scryfall](https://scryfall.com), and keeps your scan history, collection and decks on the phone.

## Features

- **Booster boxes** — under *Boosters* on the Collection tab. Pick your box from 310 products and the app creates one folder per booster pack inside it (36 for a Murders at Karlov Manor Play box, 12 for a Collector box…), plus a folder for any box topper. The pack count can be changed, and loose boosters or unlisted boxes work too.
- **Pack scanning** — open a folder, tap *Scan cards* and show each card to the camera. Cards are filed as they are recognised, with a running value, a Foil switch, Undo and *Next pack*. They join your collection too.
- **Cardmarket prices** — trend, lowest and 30-day average, normal and foil.
- **Scan** — hold the card in the frame and it is recognised automatically (Auto scan), or turn Auto scan off and tap the shutter. Torch toggle and manual name search included.
- **Scan sessions** — cards you scan are kept together as a session. Tap *Review* on the Scan screen, or open it later from *Scan history* in the side menu, and move all of it, or the cards you tick, to your collection, a box or a deck. A session ends when you've moved all of it, tap *End session*, or leave a gap of three hours.
- **To** — choose your collection, a box or a deck on the Scan screen and every scan goes straight there while the camera stays open, with Undo. *Just look up* opens the card's page instead. Boxes and decks have a tab each. With more than eight of them, the ones used lately come first and there's a search.
- **Scan sounds** — every card the camera recognises gives a beep. In Settings, add amounts with a sound each, such as a chime from €5 and a fanfare from €50. A valuable card plays the sound of the highest amount it reaches instead of the beep. Pick from five sounds of the app's own or any notification sound on your phone. They use the media volume, and stay quiet when the phone is on silent or vibrate unless you say otherwise.
- **Scan times** — turn on *Show scan times* in Settings to see how long each card took to read, look up and save.
- **History** — every scan or search, newest first; one tap adds a card to your collection.
- **Versions and foils** — *Version* on the scan message, or *Change version* on a card's page, lists every printing with its picture and price. *Foil* marks a copy as foil, in your collection, decks and packs, and values it at the foil price.
- **Collection** — quantities, total card count and approximate value (Cardmarket), name filter, export as CSV.
- **Filters** — narrow the collection by colour, mana value, type, rarity, foil and what cards do, or search by name or type.
- **Card tags** — cards are labelled Lifegain, Mill, Tokens, Counters, Removal and so on, in lists and on their page.
- **Set completion** — how much of each set you own, which cards are missing and roughly what they'd cost, counting each card once or every version. Card lists are downloaded once per set, then work offline.
- **Swiping** — swipe left or right to go through the tabs on a page, and on to the next tab of the app. Before the first one, *Cards* in the collection, comes the side menu. The life counter doesn't react to it during a game.
- **Tablets** — turn the tablet and the app turns along. Sideways, the tabs are at the side, lists and boxes use several columns, and the life counter faces the long sides. Phones stay upright.
- **Boxes** — the Collection tab shows your cards by where they are: *Unsorted*, *In Decks*, and boxes you make yourself. A copy is in one place at a time. Putting it in a deck takes it out of its box, and taking it out of the deck makes it unsorted. *Select* in Unsorted puts many cards in a box at once. Cards in any box can be sorted by name, price, copies, mana value, colour, rarity or set, and boxes by name, value or number of cards.
- **Import cards** — tap *Add* on the Collection tab or *Add cards* in a box, choose *Import a list*, then choose a CSV file from Moxfield, Archidekt, ManaBox, Dragon Shield, Deckbox or this app, or paste a list. You see what was found before it's added, and choose where it goes: unsorted, a box or a new box.
- **Decks** — create, rename and delete decks; add cards from any card page; export the decklist in the `4 Lightning Bolt (M10) 146` format that Moxfield, Archidekt and MTG Arena import.
- **Add cards by name** — *Add* on the Collection tab, or *Add cards* on a deck or a box, searches Scryfall by name, type, colour, mana value, rarity or what a card does. In a deck with a format, only cards that fit it are shown.
- **Test decks** — build a deck from any cards, owned or not, without touching your collection. It shows what you'd still have to get and what that costs, and can be built for real later.
- **Compare decks** — two decks side by side: which cards differ, value, types and mana curves. *Copy to a test deck* makes a copy to try changes on, and comparing the two shows what the changes would cost.
- **Shopping list** — beside your decks on the Decks tab: every card your decks still need in one list, with Cardmarket prices and a total. Tick cards off as you get them, choose which decks count, and share the list.
- **Playtest** — on a deck's *Overview*, with *Check deck*, *Suggestions* and *Compare*. Shuffle any deck, owned or not, and play it alone: opening hand, mulligans, draws, tapping, graveyard, exile and command zone, with Undo. It also gives the odds of a good opening hand.
- **Import a decklist** — tap *New deck*, then paste a list from Moxfield, Archidekt, MTG Arena and the like. The app uses copies you own that no other deck needs, and marks the rest as missing, with what they cost.
- **Missing cards** — see, share and tick off what a deck still needs. Scanning a missing card into the deck ticks it off too.
- **Deck formats and commanders** — choose a format, then star your commander, or two that can pair (partners, backgrounds, Doctor's companions). *Check deck* reports legality, stats and, for Commander, the bracket, Game Changers and combos.
- **Deck scores** — *Check deck* rates Commander decks out of 100 for power, mana and balance (enough ramp, card draw, removal and board wipes), shows where the points come from and what would help most. Other formats get the mana score. *Compare decks* shows how a change moves mana and balance.
- **Bracket badge** — Commander decks show their estimated bracket on the Decks tab and on their own page. It is worked out again after the deck changes.
- **List and column views** — see a deck as a list or as stacks of overlapping cards, grouped by type or mana value. Tap a heading to fold its cards away.
- **Deck tags** — label decks Lifegain, Mill or anything you like, and filter the Decks tab by tag.
- **Sideboard and maybes** — each deck has a place beside it for its sideboard and for cards you're still thinking about. Neither counts towards the deck. Hold a card in the deck to move it there. Imported lists keep theirs, and exported lists include the sideboard.
- **Tokens** — on a deck's *Overview*: every token and emblem its cards make. *Playtest* can put them into play.
- **Deck history** — what you added and cut, and when, up to the last 500 changes. *Go back* returns the deck to how it was before.
- **Deck notes** — write down how a deck plays, on its *Overview*.
- **Life counter** — for 2 to 6 players, each panel facing its player around the table. Counts life, commander damage from each player (and each partner), poison, experience and commander tax, and shows who is out. Tap for 1 life, hold for 10. The corners have *Can't lose* (the shield), commander tax, the *Tracker* and poison, with commander damage from each player beside them: tap to add one, hold to take one back. The rest is in the *Tracker*. The game is kept if the app closes; *End or reset game*, in the menu that pulls out from the right edge, starts the next one.
- **Game tools** — in the same menu: draw who goes first; a turn timer that passes the turn clockwise and adds up everyone's time; dice and coins; day and night; a log of every change, with undo; card lookup with rulings; and Planechase, with its planar die. Tap a player's name for the monarch, the initiative, and their mana and storm counts. Turns, markers and the plane are shared with friends in the game.
- **Warnings** — a player's part of the life counter glows red when they're close to losing: 5 life, 7 poison, or 16 damage from one commander. With a card such as Platinum Angel, *Can't lose* keeps them in the game, even at zero life. Anyone who is out turns grey, with a skull and where they came.
- **Player colours** — tap the dot beside a name while setting up, or open the *Tracker* during a game, to pick from 12 colours. Saved players keep theirs, and friends pick their own on their own phone.
- **Players** — a profile for everyone you play with, with their colour. Pick them when setting up the life counter, and each player gets a record of wins, losses and draws, overall and with each deck.
- **Deck records** — pick the decks in play and the result goes on each one's record of wins, losses and draws, with who it was against. Results can be added and removed by hand too.
- **Suggestions** — for Commander decks: how many lands, ramp, card draw, removal and board wipes you have against common rules of thumb, and cards that suit the commander or fill the gaps, most played first. Cards you own can be added straight away.
- **Account** — optional. Log in with an email and password and everything above is saved online and kept the same on every phone you log in on, apart from settings and a game in progress. It works offline and catches up later. Several people can take turns on one phone: each sees only their own cards. *Empty this account* on the Account page deletes everything saved in it.
- **Theme** — pick a colour for the app in Settings, or slide to any other, and choose light, dark or the same as the phone. It's kept on each phone.
- **Friends** — every account gets a friend code when it's made, shown on the Friends tab. Add someone by entering theirs. The Friends tab lists them with the games you've played together, your record in those, and the decks, cards and record of what they share, with a search once there are six or more. You choose for each friend whether they see your collection, your decks, both or neither. *Invite* friends when setting up the life counter, or from their menu on the Friends tab. Only those you invite see the game; they get a message wherever they are in the app, and join with their own deck or decline. Once the game starts, everyone sees the same life totals and can change them; the result goes on their record.
- **Playgroups** — name the group you play with, under *Playgroups* on the Friends tab, and invite people with its code, its QR code, or by asking friends in the app. When a game on the life counter ends, choose the group it counts for. Everyone in the group sees the leaderboard, who beats whom, the best decks and every game, for this month, this year or all time. People without an account count too, under the name they play as, and get those games if they join later. Games finished without a connection are added once there is one. The group's owner can rename it, remove people or games, and delete it.
- **Friends' collections and decks** — a friend's collection has the same boxes, search and filters as yours. Give their decks one to five stars and leave comments. The deck's owner and everyone they share their decks with can see them. You can delete your own comments, and any on your decks.
- **Card page** — image (tap to flip double-faced cards), rules text, set, rarity, Cardmarket and USD prices with a refresh button, and your copies in the collection and each deck.
- **Condition, language and labels** — on a card's page, note which copies are Played, German and so on, and label cards Signed, Favourite or anything you like. Filter your collection by them. CSV imports read condition and language, and exports include them. Prices don't change with condition.
- **Rules** — Magic's full rules in the side menu and in the life counter's tools. Search for a word or a rule number, or look through the chapters. They're downloaded from Wizards of the Coast the first time, and work without a connection after that.

Everything is stored locally on the phone (Room database). Without an account, the app only goes online to look cards up on Scryfall, download Cardmarket's price guide, Magic's rules and Scryfall's card tags, check Commander decks with Commander Spellbook, and check GitHub for app updates.

## How it identifies a card

1. The photo is cropped to the on-screen frame and run through ML Kit text recognition (offline).
2. If the bottom-left info line is readable (set code + collector number, cards from 2014 on), it looks up that exact printing and checks the name matches.
3. Otherwise it does a fuzzy name search, then compares every version of that card with whatever small print it could read: set code, collector number, artist, copyright year and the set of the box you're opening. If several versions fit equally well, it says so.
4. If nothing matches, you can correct the name and search manually.

## Getting the APK

**From GitHub:** on your phone, open the [latest release](https://github.com/wolfpuplink/MTG-Scanner/releases/latest), download `ScryWolf.apk` and open it. After that, the app offers new versions itself when it starts.

**From source, with Android Studio:** Open this folder in Android Studio, let it sync, then **Build ▸ Build App Bundle(s) / APK(s) ▸ Build APK(s)**. The APK lands in `app/build/outputs/apk/debug/`.

**Installing on the phone:** copy the APK to the phone, open it, and allow "Install unknown apps" for your file manager or browser when prompted.

Requires Android 8.0 (API 26)+.

## Notes

- Prices come from Cardmarket's public [daily price guide](https://www.cardmarket.com/en/Magic/Data/Price-Guide), matched by Cardmarket product id. The app refreshes it once a day on Wi-Fi, or whenever you tap refresh on the Booster boxes page. Until the first download, or for a card the guide lacks, it shows the Cardmarket price that Scryfall republishes. Cardmarket prices are in euros.
- Cards in decks and boxes are part of the collection. Adding a card to a deck uses a copy you own that isn't in another deck, or adds one to the collection. Taking it out of the deck leaves it in the collection. Missing cards in an imported deck are the exception: they join the collection once you mark them as got or scan them in.
- Pack counts come from [MTGJSON's sealed product data](https://github.com/mtgjson/mtg-sealed-content) (MIT). When new sets come out, run `tools/build_box_catalog.py` to refresh the list.
- Every push to `main` publishes a release. Releases are signed with the `SIGNING_KEY` Actions secret, a base64 PKCS12 file. Keep a backup: phones refuse updates signed with any other key.
- Card tags come from Scryfall's community tagging project, downloaded about once a month on Wi-Fi (6 MB). It has no tag for cards that make tokens only once, so the app finds those by their text. Colour filters use colour identity.
- The bracket is the lowest whose card limits the deck fits under the [official rules of 14 December 2026](https://magic.wizards.com/en/news/announcements/commander-brackets-beta-update-december-14-2026). Game Changers and bans come from Scryfall and stay current; if Wizards changes the limits or the fast-mana category, update `CommanderBracket.kt`.
- Combos, extra turns and mass land denial come from [Commander Spellbook](https://commanderspellbook.com). Checking a Commander deck, or working out its bracket badge, sends it the card names and quantities. EDHREC's terms don't allow automated requests, so the app links to its commander pages and orders suggestions by the EDHREC rank that Scryfall publishes. Card roles come from Scryfall's tags.
- Name search is English-only; non-English cards still work when the set/number line is readable.
- Scryfall's API is free and needs no key; the client sends a User-Agent and stays under their 10 requests/second guideline.
- Accounts live in a Firebase project, named in `sync/Firebase.kt`; leave it blank and the app hides them. Each table's rows are sent as compressed records in 32 parts, and only the parts that changed. When two phones change things apart, copies of cards are added up, the newest change wins for the rest, and what was deleted stays deleted. Friends live there too (`FriendsManager.kt`): names, codes, friendships, compressed copies of what's shared, games being set up, and an inbox for results. Playgroups (`Playgroups.kt`) hold their games as one document each, and the stats are worked out on the phone (`GroupStats.kt`). `firestore.rules` holds the access rules. `functions/` is a small server that wakes the phones of whoever a friend did something for; the app then looks up what it is (`News.kt`). `tools/publish-firebase.sh` publishes both. To test against Google's emulator, start it with those rules and run the tests with `FIREBASE_EMULATOR=1`. A shared game (`SharedGame.kt`) is one document that each phone reads every three seconds while the life counter is open, adding what was counted on it since the last time.
