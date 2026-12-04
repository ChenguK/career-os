export function buildAshbyExactIdentitySelector(externalId: string): string {
  const identity = escapeCssAttribute(externalId);
  const direct = [
    `input[name="${identity}"]:not([type='file'])`,
    `textarea[name="${identity}"]`,
    `select[name="${identity}"]`,
    `input[id="${identity}"]:not([type='file'])`,
    `textarea[id="${identity}"]`,
    `select[id="${identity}"]`,
  ];
  const wrapped = ["data-field-id", "data-question-id"].flatMap((attribute) => [
    `[${attribute}="${identity}"] input:not([type='file'])`,
    `[${attribute}="${identity}"] textarea`,
    `[${attribute}="${identity}"] select`,
  ]);
  return [...direct, ...wrapped].join(", ");
}

function escapeCssAttribute(value: string): string {
  return value.replace(/\\/g, "\\\\").replace(/"/g, '\\"');
}
