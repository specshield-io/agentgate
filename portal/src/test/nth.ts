/** The element at index i, or a failed test: no non-null assertions in tests either. */
export function nth<T>(items: readonly T[], i: number): T {
  const item = items[i];
  if (item === undefined) throw new Error(`no item at index ${i} (length ${items.length})`);
  return item;
}
