export interface CompareSideParam {
  planId: string;
  version: number | null;
}

const REF_PATTERN = /^(fp_[1-9][0-9]*)(?:@([1-9][0-9]*))?$/;

export function parseCompareRef(raw: string | null | undefined): CompareSideParam | null {
  if (!raw) return null;
  const match = REF_PATTERN.exec(raw.trim());
  if (!match) return null;
  const planId = match[1];
  const version = match[2] ? Number.parseInt(match[2], 10) : null;
  if (version !== null && (!Number.isSafeInteger(version) || version < 1)) return null;
  return { planId, version };
}

export function parseCompareSearch(params: URLSearchParams): {
  left: CompareSideParam;
  right: CompareSideParam;
} | null {
  const left = parseCompareRef(params.get('left'));
  const right = parseCompareRef(params.get('right'));
  if (!left || !right) return null;
  return { left, right };
}

export function formatCompareRef(side: CompareSideParam): string {
  return side.version ? `${side.planId}@${side.version}` : side.planId;
}

export function buildCompareHref(left: CompareSideParam, right: CompareSideParam): string {
  const search = new URLSearchParams();
  search.set('left', formatCompareRef(left));
  search.set('right', formatCompareRef(right));
  return `/plans/compare?${search.toString()}`;
}
