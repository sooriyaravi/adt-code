import { referenceTypeOptions, referenceTypeStyle } from './jobReferenceTypes';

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

test('selected and historical Ref Types use their saved colour', () => {
  expect(referenceTypeStyle({'CH-REF':'#123456'}, ' ch-ref ')).toEqual({backgroundColor:'#12345620', borderColor:'#12345680', color:'#1e293b'});
  expect(referenceTypeStyle({'OLD-REF':'#ABCDEF'}, 'OLD-REF').backgroundColor).toBe('#ABCDEF20');
});
test('unconfigured or invalid colours preserve neutral appearance', () => {
  expect(referenceTypeStyle({}, '-')).toBeUndefined();
  expect(referenceTypeStyle({'CH-REF':'bad'}, 'CH-REF')).toBeUndefined();
});
