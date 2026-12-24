import { describe, expect, it } from 'vitest';
import {
  buildCompareHref,
  formatCompareRef,
  parseCompareRef,
  parseCompareSearch,
} from './compare-params';

describe('compare-params', () => {
  it('parses plan ids with and without version', () => {
    expect(parseCompareRef('fp_12@3')).toEqual({ planId: 'fp_12', version: 3 });
    expect(parseCompareRef('fp_7')).toEqual({ planId: 'fp_7', version: null });
  });

  it('rejects malformed references', () => {
    expect(parseCompareRef('fp_0@1')).toBeNull();
    expect(parseCompareRef('fp_1@0')).toBeNull();
    expect(parseCompareRef('plan_1@1')).toBeNull();
    expect(parseCompareRef('fp_1@x')).toBeNull();
    expect(parseCompareRef(null)).toBeNull();
  });

  it('builds and parses compare search params', () => {
    const href = buildCompareHref(
      { planId: 'fp_1', version: 2 },
      { planId: 'fp_2', version: null },
    );
    expect(href).toBe('/plans/compare?left=fp_1%402&right=fp_2');
    const query = href.split('?')[1];
    expect(parseCompareSearch(new URLSearchParams(query))).toEqual({
      left: { planId: 'fp_1', version: 2 },
      right: { planId: 'fp_2', version: null },
    });
    expect(formatCompareRef({ planId: 'fp_3', version: 5 })).toBe('fp_3@5');
    expect(parseCompareSearch(new URLSearchParams('left=fp_1'))).toBeNull();
  });
});
