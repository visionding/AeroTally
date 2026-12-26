import { describe, expect, it } from 'vitest';
import { navdataSearchPath, normalizeSearchQuery } from './search';

describe('global search helpers', () => {
  it('trims and caps query length', () => {
    expect(normalizeSearchQuery('  ZSPD  ')).toBe('ZSPD');
    expect(normalizeSearchQuery('a'.repeat(80))).toHaveLength(64);
  });

  it('builds encoded navdata deep links', () => {
    expect(navdataSearchPath('airports', 'ZSPD')).toBe('/navdata?tab=airports&q=ZSPD');
    expect(navdataSearchPath('airways', 'A593')).toBe('/navdata?tab=airways&q=A593');
    expect(navdataSearchPath('waypoints', 'PUD 1')).toBe('/navdata?tab=waypoints&q=PUD%201');
  });
});
