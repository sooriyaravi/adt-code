// Do not put bearer credentials into the URL, where proxies may log them.
export function notificationSocketUrl(apiBase, origin) {
  const url = new URL(apiBase.replace(/\/+$/, '') + '/notifications/socket', origin);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  return url.toString();
}
export function mergeNotifications(current, incoming) {
  const merged = new Map(current.map(item => [item.id, item]));
  incoming.forEach(item => merged.set(item.id, item));
  return [...merged.values()];
}
export function newNotifications(incoming, seen) {
  const added = [];
  incoming.forEach(item => {
    if (item?.id && !seen.has(item.id)) { seen.add(item.id); added.push(item); }
  });
  return added;
}
