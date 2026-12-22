// What a model thought before its words is in the field thinking of the turn it came before, for every program whose own
// file has it. A reply can be on several lines of its file, with other lines between them, so each part is given with the
// reply it is of. Thinking with nothing of the same reply after it, as when a reply was stopped before its first word, is
// a turn with no words, at the place where it was thought.
export function besideItsTurn(turns) {
  let parts = [], reply = null, at = 0, t = null;
  const end = () => { if (parts.length) turns.splice(at, 0, { role: 'assistant', t, text: '', thinking: parts.join('\n') }); parts = []; };
  const next = of => { if (parts.length && of !== reply) end(); reply = of; };
  return {
    thought(text, when, of = null) { const s = String(text ?? ''); if (!s.trim()) return; next(of); if (!parts.length) { at = turns.length; t = when ?? null; } parts.push(s); },
    said(turn, of = null) { next(of); turns.push(parts.length ? { ...turn, thinking: parts.join('\n') } : turn); parts = []; },
    end,
  };
}
