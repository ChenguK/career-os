/** A structural readiness check, not a word-count or factuality score. */
export function hasSubstantiveBody(text: string) {
  const body: string[] = [];
  for (const raw of text.trim().split(/\r?\n/)) {
    const line = raw.trim();
    if (
      /^(best(?: regards)?|kind regards|regards|sincerely|yours sincerely|thank you)[,!]?$/i.test(
        line,
      )
    ) {
      break;
    }
    if (!line || /^(dear|hello|hi|to the hiring).*[,!:]$/i.test(line)) {
      continue;
    }
    if (
      /^(January|February|March|April|May|June|July|August|September|October|November|December) \d{1,2},? \d{4}$/i.test(
        line,
      ) ||
      /^\d{4}-\d{2}-\d{2}$/.test(line)
    ) {
      continue;
    }
    if (/insert .*here|your (body|text|name)|lorem ipsum|\[.*\]/i.test(line)) {
      continue;
    }
    body.push(line);
  }
  return body.some(
    (line) =>
      /\p{L}/u.test(line) &&
      !/^(cover letter|application|draft|body|introduction|conclusion)[:.]?$/i.test(line),
  );
}
