const BADGE_COLOR = '#1E6B5C';
const BADGE_TEXT_COLOR = '#FFFFFF';

function setBadge(tabId, count) {
  const value = count > 0 ? (count > 99 ? '99+' : String(count)) : '';
  chrome.action.setBadgeText({ tabId, text: value });
  if (value) {
    chrome.action.setBadgeBackgroundColor({ tabId, color: BADGE_COLOR });
    if (chrome.action.setBadgeTextColor) {
      chrome.action.setBadgeTextColor({ tabId, color: BADGE_TEXT_COLOR });
    }
  }
}

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (message?.type === 'QP_STATS' && sender.tab?.id !== undefined) {
    setBadge(sender.tab.id, Number(message.count) || 0);
    sendResponse({ ok: true });
  }
  return undefined;
});

chrome.tabs.onUpdated.addListener((tabId, changeInfo) => {
  if (changeInfo.status === 'loading') setBadge(tabId, 0);
});

chrome.tabs.onRemoved.addListener((tabId) => {
  setBadge(tabId, 0);
});
