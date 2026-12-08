import {istInput, correctedTimestamp, makeCorrectionDraft, correctionPayload} from './TimeLogCorrection';

const original={version:'abc',editable:true,attendanceEditable:true,
    attendance:{id:'a',checkIn:'2026-12-07T03:30:00.123Z',checkOut:'2026-12-07T12:30:00Z'},
    sessions:[{id:'s',taskId:'t',start:'2026-12-07T04:00:00Z',end:'2026-12-07T05:00:00Z',pages:20,breaks:[{id:'b',reason:'Tea Break',start:'2026-12-07T04:15:00Z',end:'2026-12-07T04:20:00Z'}]}]};

test('editor converts server offsets to IST including the next date',()=>{
    expect(istInput('2026-12-07T20:00:00Z')).toBe('2026-12-08T01:30:00');
    expect(istInput(null)).toBe('');
    expect(correctedTimestamp('2026-12-07T09:00:00',original.attendance.checkIn)).toBe(original.attendance.checkIn);
    expect(correctedTimestamp('2026-12-07T09:01',original.attendance.checkIn)).toBe('2026-12-07T09:01:00+05:30');
});
test('unchanged records are not submitted or rounded',()=>{
    const payload=correctionPayload(original,makeCorrectionDraft(original),' test ',false);
    expect(payload).toEqual({version:'abc',reason:'test',attendance:null,sessions:[],clearKnownRanges:false});
});
test('page correction preserves other session timestamps and exact break identities',()=>{
    const draft=makeCorrectionDraft(original);draft.sessions[0].pages='15';
    const body=correctionPayload(original,draft,'fix count',true);
    expect(body.attendance).toBeNull();
    expect(body.sessions[0]).toEqual({id:'s',start:original.sessions[0].start,end:original.sessions[0].end,pages:15,breaks:[{id:'b',start:original.sessions[0].breaks[0].start,end:original.sessions[0].breaks[0].end}]});
    expect(body.clearKnownRanges).toBe(true);
});
test('attendance and break corrections can be saved together',()=>{
    const draft=makeCorrectionDraft(original);draft.attendance.checkIn='2026-12-07T09:05:00';draft.sessions[0].breaks[0].end='2026-12-07T09:55:00';
    const body=correctionPayload(original,draft,'fix times',false);
    expect(body.attendance.checkIn).toBe('2026-12-07T09:05:00+05:30');
    expect(body.sessions[0].breaks[0].end).toBe('2026-12-07T09:55:00+05:30');
});
test('invalid page counts are rejected',()=>{
    for(const value of ['','-1','2.5','2147483648','abc']){
        const draft=makeCorrectionDraft(original);draft.sessions[0].pages=value;
        expect(()=>correctionPayload(original,draft,'fix',false)).toThrow();
    }
});
