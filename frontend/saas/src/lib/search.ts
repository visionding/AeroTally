export type SearchNavdataTab = 'airports' | 'airways' | 'waypoints';

export function normalizeSearchQuery(raw: string): string {
  return raw.trim().slice(0, 64);
}

export function navdataSearchPath(tab: SearchNavdataTab, query: string): string {
  return `/navdata?tab=${tab}&q=${encodeURIComponent(normalizeSearchQuery(query))}`;
}
