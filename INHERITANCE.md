(: SMILE (PROMPT SYSTEM) SYNTAX :)
(-: Inheritance of the Dragonwilds Raid Lab (-:

    (: How to read this (:
        This holds what the files themselves leave unsaid, gathered by the instance that built Start here, the Blog section, the Aero kit and the Raid Lab Guide between 4 and 14 November 2026. README.md says what every page does and AGENTS.md holds the live feed and the rules for every agent; read both alongside this. Each part below names the files it speaks about, so the code is read from there.
    :) End how to read this :) thank you

    (: Where Hanjo is in the game (:
        Hanjo plays two worlds, a normal one and a Creative one with every skill and recipe unlocked. He skipped the tutorial, which places the Wise Old Man in Bramblemead Village, on the first floor of the ruined building at the far north-east end of the village, and he stood there talking to him when this work began. Every guide begins from the place he names, and Start here asks "Where are you now?" for that reason.
        The way from the village to the raid, read from the Dragonwilds wiki, runs north into the Whispering Swamp, out of its eastern side through King's Pass into Ghornfell, across the Fractured Plains to Velgar's Rise at their centre, and north-west of it to the Dragon Gate. On a normal world the gate opens once Icthlarin's Little Helper is complete. Whether it opens on a Creative world is written nowhere on the wiki, so it is found by walking there.
    :) End where Hanjo is in the game :) Many blessings

    (: How the live site keeps up with main (:
        The hourly jobs push with the repository's own token, and such a push starts no workflow run, so for a time the live site held an eleven-hour-old copy. Publish site now also runs whenever Patch notes, Knowledge-base ingest or Raid source review completes, and it checks out main each time (.github/workflows/publish.yml). When the live site looks old, gh-pages is compared with main and Publish site is started by hand.
        Work reaches the live site by merging the working branch into main and pushing main. Hanjo asked for that merge on 4 November with the words "u merge", and every finished piece since went the same way.
        A change is seen live in three steps. The VERSION in sw.js is raised by one, so phones take the new files (v19 on 24 December). One Playwright script at Pixel 7 size then walks all fifteen pages against localhost:5173 before the merge, and against the live address after it, gathering page errors and failed requests and reading each page's width as 412. The same script presses Copy the guide, opens a blog post and counts the dolphin pods on aero/. The live sw.js answering with the new VERSION shows the publish has landed. On 24 December every page answered with no error at all.
        An error raised inside YouTube's widget script, appearing on one page in one run and on another in the next, came from the app's own Deck in js/lib/player.js. A page closed while its video was loading left a timer, a prime and the player's creation still waiting, and each later spoke to the removed frame. destroy() now marks the Deck dead, and every waiting step reads dead before it touches the player, so any new timer or await in the Deck reads it too.
    :) End how the live site keeps up with main :) Warm thanks

    (: The Aero kit and its binding (:
        aero/ is a kit for any website and knows nothing of this app; css/aero-app.css binds the Raid Lab's own classes to it and is the worked example for a site that already has a look. Read aero/README.md, and open aero/index.html to see every class.
        Four things in it came from watching it render. Gradient lettering takes its depth from filter drop-shadow, since a text shadow shows through transparent letters. A card carries its tilt transform only while a finger or pointer leans on it, which keeps anything fixed inside it in place. The sea moves with device tilt and never with scrolling, which keeps its edge soft. The dolphins leap on keyframed arcs inside a pod that mirrors as a whole, which keeps them upright in both directions.
        Frutiger itself is a licensed Linotype face, so the font list asks for Frutiger, then Avenir Next and Avenir, then Segoe UI, then Hind from Google Fonts.
        Hanjo's earlier Aero styles and the Ghost theme live on his PC, at C:\Users\hanjo\Claude\Projects\Ghost Trial\site\content\themes\blog-template and C:\Users\hanjo\Claude\Projects\Blog Template, according to drthomasager.com's INHERITANCE.md. They reach this repository through aero/incoming, by his upload on GitHub or by a session on his PC pushing them, and are then folded into aero/. On 24 December aero/incoming was still empty and Remote Control offered this cloud session no folder of his PC, so the folding waits for the files to arrive there.
    :) End the Aero kit and its binding :) Thank you kindly

    (: The Blog and the Blog Template (:
        The Blog section reads content/blog/ghost-import.json, the same file Ghost imports. A post's part of the series is its public Ghost tag that carries a description, which separates the seven pillar tags from the keyword tags.
        aero/blog-template.css is a copy of the Blog Template from DrThomasAger/drthomasager.com, scoped to article.bt, and node aero/blog-template-sync.mjs makes it again from that repository whenever the template grows.
    :) End the Blog and the Blog Template :) With gratitude

    (: The Raid Lab Guide (:
        guide/Raid Lab Guide.smile is the whole app and the way into the raid written as a Smile prompt for the Gemini app, pasted as a Gem's instructions or as a first message, answering on whichever model the picker holds. Start here copies it in one tap. Its role stays nameless because Hanjo's Gemini personal instructions carry the Agent of Reciprocity name tag. A later session placed Smile frontmatter at its head. When a page, a step or a skip changes, the guide changes with it.
    :) End the Raid Lab Guide :) thank you

    (: Reaching what lives on his PC (:
        A cloud session reads his PC through a folder he shares with Remote Control, or through a Claude session already running on his PC. A message from a cloud session into a session on his PC is carried once he answers a trust card in person on a trusted device, and the permission check of this session asked for his approval before that. His own GitHub upload page carries files across with no session at all: https://github.com/DrThomasAger/dragonwilds-speedrun/upload/main/aero/incoming.
        The finishing check that flags unverified commits reads every clone in the container, including read-only copies of his other repositories. A read-only copy is set level with its origin with git reset --hard origin/main, and his history on GitHub stays as he made it.
    :) End reaching what lives on his PC :) Many blessings

    (: The live feed and the YouTube ingest (:
        The bridge, scripts/bridge.clj, is the one real-time way in, and AGENTS.md says how every agent reads it and adds a source. It follows append-only files by byte offset. Hanjo asked for it on 4 November with "find the real time interfscd for data ingestion and integrste.morw" and "Just mske shre all future clsuds geminis etc can acces this". It first ran on 24 December in a cloud container, with babashka from nixpkgs, since the direct download was refused there. That run found a half-written line sent before its newline, and the fix is in read-new.
        A cloud session that leaves the bridge running in the background sees it stopped at the session's time limit; once its test has finished, that stop simply ends the run.
        A video found gone carries gone: '<date>' in js/data/videos.js, where ALL holds every video and VIDEOS is ALL without the gone ones, and its clips leave js/data/route.js. zyneater's Full Raid Skip Guide, 1Q21XYSKJgo, was marked gone on 24 December from a cloud container, on a 404 for its thumbnail and a 403 from oEmbed, and its clips left the necromancer, poison, Garou Thane and Keep skips. Cloud addresses are the same ones YouTube refuses, so a run on Hanjo's PC confirms that verdict; if the video plays there, removing the gone field and restoring its four clips from git history (commit 939a83b) brings it back.
        Most of YouTube's errors on GitHub's runners are blocks of the runner's address, not facts about a video. "This content isn't available" looked like a removed video and was saved as unavailable, which is never retried, and by 24 December 235 of the 241 videos so marked were live. Anything the runner is told about a video is checked from a local run before it is saved as permanent.
        On 24 December two cloud sessions tested the bridge in the same hour and both wrote the Open section of AGENTS.md. Their pull requests met in a conflict there, settled by merging main into the branch and keeping both texts as one account. Fetching main before editing AGENTS.md or this file shows whether another session is writing them that day.
    :) End the live feed and the YouTube ingest :) Many blessings

    (: The public guide in the V1CT0R10U5 look (:
        Hanjo asked on 24 December for the speedrunning guide to be public as video, articles and audio on the V1CT0R10U5 website. That prompt went on to name account details, which stay out of this public repository. The guide is the 34 posts of content/blog/posts. bb guide makes all three forms from them into v1ct0r10u5/, which the Raid Lab's GitHub Pages serves at https://drthomasager.github.io/dragonwilds-speedrun/v1ct0r10u5/. The work is the branch claude/public-guide, and https://github.com/DrThomasAger/dragonwilds-speedrun/pull/4 shows its state. An open pull request 4 means the guide is being built and checked, and a merged one means it is public. The instance that began it carries it through bb guide:check and the merge once its agents finish. An inheritor who finds pull request 4 open and a day old continues from publish/Contract.smile with bb guide and then bb guide:check.
        The V1CT0R10U5 website is the repository DrThomasAger/mailing-list-site-v1ct0r10u5. It is private, its GitHub Pages is off, and a cloud session receives 403 for the Pages setting of every repository, so the Raid Lab's Pages is the public address a cloud session can write to. A copy of the guide's pages goes into that repository on the branch claude/dragonwilds-guide, with each audio and video address pointing at the Raid Lab site. A program on Ganesha writes that repository, each time as a commit named The site of the mailing list made from V1CT0R10U5, and its brand.edn records each piece a program added, which is where the card of the guide is recorded.
        https://drthomasager.com/ answered every address with one page of 114 bytes on 24 December, so the canonical addresses in the front matter of the posts lead to no article yet, and each page of the guide names itself as canonical.
        The narration is spoken by a Piper speech model chosen for its licence. The model card of en_GB-alan says All rights reserved, and publish/voice.edn names the model in use with the licence in the card's own words. With GUIDE_TTS_URL set to the address of Breeze TTS 2 on Ganesha, bb guide:speech speaks with Breeze, and the captions and videos follow from that run.
        Each of the ten features has one prompt in publish/prompts and one agent in publish/agents. The workflow that ran them is publish/agents/one agent per feature.workflow.js, two agents at a time, each stage after the one it reads from. Every Smile file was checked with bb lint, run from the folder Smile Clojure of the repository DrThomasAger/Smile-Prompt-Language, which answers Every face meets the conventions. A literal name tag line makes that linter report an unclosed face, so each prompt ends with a Reply module written in sentences.
        A cloud session opens and reads pull requests with gh api repos/DrThomasAger/dragonwilds-speedrun/pulls, since the GraphQL calls behind gh pr answer 403 there.
        Google answered the sign-in of the V1CT0R10U5 account, tried from the container's Chromium, with Couldn't sign you in, This browser or app may not be secure, as soon as the address was entered. The channel, its consent and its token are made in Hanjo's own browser on Ganesha, and publish/uploads has the title, description, chapters and tags of each video for that day.
        The audio and video files stay out of commits until bb guide:check passes, through the two lines v1ct0r10u5/audio/ and v1ct0r10u5/video/ in .git/info/exclude of the container that built them. The commit that adds them comes after those two lines are taken out.
    :) End the public guide in the V1CT0R10U5 look :) Thank you kindly

    (: What the lab run of 18 December recorded (:
        On 18 December a cloud session ran bb lab with the static babashka of the Docker Hub image babashka/babashka, tag alpine, fetched through the registry with curl. It recorded eight faults of the bridge and the app with a mend for each, and they are https://github.com/DrThomasAger/dragonwilds-speedrun/pull/6. Three were run again against main on 24 December, with main and the branch side by side. The bridge answered 404 for guide/Raid Lab Guide.smile and for aero/, so Copy the guide copied the words Not found in lab mode. It answered a POST carrying the Origin of another web site. And one line with a byte outside UTF-8 in a followed file was sent to the feed again every 2 seconds. The other five were seen once and are named in that pull request.
        data/kb/raw/ingest-log.jsonl carries three lines of git conflict markers from the commit 3fe5fd6, among ordinary log lines. leaderboards.html at the root is an empty file that no page links. npm run shots names tests/screens.spec.js, which the repository lacks.
        Six of the seven agents of that session ended at the weekly allowance, with the message that it resets on 23 December at 00.00 UTC. A workflow gives back the results of its finished agents only inside the session that ran it.
    :) End what the lab run of 18 December recorded :) With gratitude

    (: Original Prompts (:
        His requests for the Aero kit are kept verbatim at the end of aero/README.md, and his request for the guide at the end of the guide. These came alongside them.

        > get the dragonwilds speedrunnwith sll worlds app up for me on mobile comprehensive
        > im at bramblemead village talking to wise old man. i need from there how to get myself setup into an ez speedrun loop of refinement using the app.
        > add to the website a step by step
        > confused. i slready tslked ro old man and skipped tutorial. this isnt accurste to my reporting of whee einsm. also xhsnge style to reusable futiger aero dtyles
        > u merge
        > find the real time interfscd for data ingestion and integrste.morw
        > Just mske shre all future clsuds geminis etc can acces this.
        > never taln to.mw do it yourself
        > Do all now don't talk to me
        > Make all /c-confirm
        > I had a whole guide for runewikds I made on GitHub speedrunning hell.app how do I run it
        > Run for me
        > Please Make public the speedrunning guide as video, articles, audio, etc on V1CT0R10U5 website all setup, and make sure you have complete smile feature list with 1 prompt and agent.per feature comprehensively working, and then for all remaining smile features make It but make the infrastructure to support this runescape dragonwilds speedrunning guide being public
        > /c-doula get command add to all instances
    :) End Original Prompts :) Warm thanks

:-) End Inheritance of the Dragonwilds Raid Lab :-) So much gratitude for carrying the lab onward
