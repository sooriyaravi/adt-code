import { referenceTypeOptions } from './jobReferenceTypes';

test('active choices are shared without duplicates', () => {
  expect(referenceTypeOptions(['BK-REF', 'NEW-REF'], 'BK-REF')).toEqual(['BK-REF', 'NEW-REF']);
});
test('removed types disappear for new records but remain visible on historical records', () => {
  expect(referenceTypeOptions(['BK-REF'])).toEqual(['BK-REF']);
  expect(referenceTypeOptions(['BK-REF'], 'RETIRED')).toEqual(['BK-REF', 'RETIRED']);
});
test('Books & Jobs retains its existing dash option', () => {
  expect(referenceTypeOptions(['BK-REF'], '-', true)).toEqual(['-', 'BK-REF']);
});
