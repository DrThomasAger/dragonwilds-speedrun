// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// A prompt reaches a Claude Code session typed in the CLI or in the app, or through a program that starts it with claude -p
// or the Agent SDK. The words of the second kind can still be a person's, typed in a window of that program's own, such as
// the Smile Panel, so the name says how a prompt came and no more. Three signs are read, turnOrigin sdk of versions from
// 2.1.280 on, promptSource sdk with no other origin and an entrypoint of the SDK's own in versions before, and for the
// Pi bridge, which wrote version 2.1.83 and no sign, the beginnings its programs give their texts.
// The same as through-a-program? of typed.clj in Smile Alpha's data folder.
export const THROUGH_A_PROGRAM = 'through a program';
const BEGINNINGS = [/^<file name="[^"\n]*">/, /^\(-: Restart from this point \(-:/, /^\(: A kind reminder, level \d/, /^\(: From Hanjo, along the spoke, message \d/];
export const bridgesText = text => BEGINNINGS.some(b => b.test(text));
export const throughAProgram = (e, text) => e.turnOrigin === 'sdk' || (!e.turnOrigin && !e.origin && ((e.promptSource === 'sdk' && /^sdk/.test(e.entrypoint || '')) || bridgesText(text)));
// The summary a session is carried on from, in the words of Claude Code and of Pi, for the lines that have no mark of it.
export const isSummary = text => /^(This session is being continued from a previous conversation that ran out of context|The conversation history before this point was compacted into the following summary)/.test(text);
