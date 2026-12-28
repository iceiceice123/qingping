/**
 * Site adapters are deliberately small: a hostname rule plus selectors that
 * identify feed/search "cards" (never comments or page chrome).
 * Add a target in shared/default-config.json, then add its host pattern and
 * selectors here. Android targets only need `androidPackages` in the shared
 * config.
 */
export const SITE_ADAPTERS = {
  bilibili: {
    hostPattern: /(^|\.)bilibili\.com$/i,
    cardSelectors: [
      '.feed-card',
      '.bili-video-card',
      '.bili-live-card',
      '.bili-dyn-list__item',
      '.bili-dyn-item',
      '.rank-item',
      '.video-page-card-small',
      '.article-card',
    ],
  },
  zhihu: {
    hostPattern: /(^|\.)zhihu\.com$/i,
    cardSelectors: [
      '.TopstoryItem',
      '.ContentItem',
      '.SearchResult-Card',
      '.Feed-item',
      '.List-item',
      '.HotItem',
    ],
  },
};

export function detectSite(hostname) {
  for (const [id, adapter] of Object.entries(SITE_ADAPTERS)) {
    if (adapter.hostPattern.test(hostname)) return id;
  }
  return null;
}
