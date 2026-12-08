import { productionSeconds, buildDailyAggrRows, buildAggrRows } from './TimeLog';

const H = 3600;
const M = 60;
const session = (id, date, start, end, extra = {}) => ({
    id, userId: 'employee-1', employee: 'Employee One', initial: 'E', date,
    project: 'XML', status: 'Complete', startTimeRaw: `${date}T${start}:00+05:30`,
    endTimeRaw: `${date}T${end}:00+05:30`, workingSecondsRaw: 3 * H,
    breakCount: 0, breakSecondsRaw: 0, lunchCount: 0, lunchSecondsRaw: 0,
    pages: 1, timeline: [], workedHrs: '3h 00m', breakHrs: '0h 00m', lunchHrs: '0h 00m',
    ...extra,
});

test('gross shift less lunch and break yields 8h 15m', () => {
    expect(productionSeconds(9 * H, 15 * M, 30 * M)).toBe(8 * H + 15 * M);
});
test('no negative hours and no duplicate deduction of already-net fallback', () => {
    expect(productionSeconds(10 * M, 20 * M, 30 * M)).toBe(0);
    expect(productionSeconds(null, 15 * M, 30 * M, 8 * H + 15 * M)).toBe(8 * H + 15 * M);
    expect(productionSeconds(0, 0, 0, H)).toBe(0);
});
test('daily aggregation uses attendance and totals separate lunch intervals', () => {
    const date = '2026-12-07';
    const attendance = { manualCheckInRaw: `${date}T09:00:00+05:30`, manualCheckOutRaw: `${date}T18:00:00+05:30` };
    const event = (type, time) => ({ type, rawTime: new Date(`${date}T${time}:00+05:30`) });
    const a = session('a', date, '09:30', '12:00', { ...attendance, breakCount: 1, breakSecondsRaw: 15 * M, lunchCount: 1, lunchSecondsRaw: 10 * M, timeline: [event('lunch-start','11:00'),event('lunch-end','11:10')] });
    const b = session('b', date, '13:00', '17:30', { ...attendance, lunchCount: 1, lunchSecondsRaw: 20 * M, timeline: [event('lunch-start','13:30'),event('lunch-end','13:50')] });
    const [day] = buildDailyAggrRows([a,b]);
    expect(day.workedHrs).toBe('9h 00m');
    expect(day.lunchHrs).toBe('0h 30m');
    expect(day.productionHrs).toBe('8h 15m');
    expect(day.productionSeconds).toBe(8 * H + 15 * M);
});
test('weekly/monthly sums each day once and preserves legacy task hours', () => {
    const a = session('a','2026-12-06','09:00','18:00',{breakSecondsRaw: 15*M,lunchSecondsRaw:30*M});
    const b = session('b','2026-12-07','09:00','17:00',{breakSecondsRaw: 10*M,lunchSecondsRaw:30*M});
    const [period] = buildAggrRows([a,b]);
    expect(period.productionHrs).toBe('15h 35m');
    expect(period.workedHrs).toBe('6h 00m');
});
test('reloaded correction recalculates and keeps same-name employees separate', () => {
    const a = session('a','2026-12-07','09:00','18:00',{breakSecondsRaw: 30*M});
    const b = {...a,id:'b',userId:'employee-2',breakSecondsRaw:60*M};
    const rows = buildDailyAggrRows([a,b]);
    expect(rows.map(r=>r.productionHrs)).toEqual(['8h 30m','8h 00m']);
    expect(buildDailyAggrRows([{...a,breakSecondsRaw:15*M}])[0].productionHrs).toBe('8h 45m');
});
test('overnight shift uses full timestamp dates and missing span uses net fallback', () => {
    const a = session('a','2026-12-06','22:00','23:00',{endTimeRaw:'2026-12-07T06:00:00+05:30',breakSecondsRaw:30*M});
    expect(buildDailyAggrRows([a])[0].productionHrs).toBe('7h 30m');
    expect(buildDailyAggrRows([{...a,startTimeRaw:null,endTimeRaw:null,workingSecondsRaw:2*H}])[0].productionHrs).toBe('2h 00m');
});
