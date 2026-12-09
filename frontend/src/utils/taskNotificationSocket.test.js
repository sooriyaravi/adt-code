import { mergeNotifications, newNotifications, notificationSocketUrl } from './taskNotificationSocket';

test('uses WSS for the production API without putting credentials in the URL', () => {
  expect(notificationSocketUrl('https://arrowdatatech.com/api', 'https://example.com'))
    .toBe('wss://arrowdatatech.com/api/notifications/socket');
});
test('supports localhost and relative API paths', () => {
  expect(notificationSocketUrl('http://localhost:8080/api/', 'http://localhost:3000'))
    .toBe('ws://localhost:8080/api/notifications/socket');
  expect(notificationSocketUrl('/api', 'https://example.com'))
    .toBe('wss://example.com/api/notifications/socket');
});
test('deduplicates repeated delivery and batches distinct notification IDs', () => {
  const seen = new Set(['previous']);
  expect(newNotifications([{id:'previous'}, {id:'new'}, {id:'new'}, null], seen))
    .toEqual([{id:'new'}]);
  expect(newNotifications([{id:'new'}], seen)).toEqual([]);
  expect(mergeNotifications([{id:'new'}], [{id:'new'}, {id:'next'}]))
    .toEqual([{id:'new'}, {id:'next'}]);
});
