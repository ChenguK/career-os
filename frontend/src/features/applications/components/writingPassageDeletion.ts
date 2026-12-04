/** Preview mirrors the server's boundary-local cleanup; it never persists writing. */
export function passageDeletionPreview(letter: string, start: number, end: number) {
  const left = letter.slice(0, start),
    right = letter.slice(end),
    l = left.search(/\s*$/),
    gapLeft = left.slice(l),
    gapRight = right.match(/^\s*/)?.[0] ?? "";
  const before = left.slice(0, l),
    after = right.slice(gapRight.length);
  if (!before) {
    return after;
  }
  if (!after) {
    return before;
  }
  const join =
    gapLeft.includes("\n") || gapRight.includes("\n")
      ? gapLeft.includes("\n\n") || gapRight.includes("\n\n")
        ? "\n\n"
        : "\n"
      : gapLeft || gapRight
        ? " "
        : "";
  return before + join + after;
}
