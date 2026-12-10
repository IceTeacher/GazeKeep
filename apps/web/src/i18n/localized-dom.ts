export function setText(root: ParentNode, selector: string, value: string) {
  const el = root.querySelector(selector);
  if (el) el.textContent = value;
}

export function setAttr(root: ParentNode, selector: string, name: string, value: string) {
  const el = root.querySelector(selector);
  if (el) el.setAttribute(name, value);
}
