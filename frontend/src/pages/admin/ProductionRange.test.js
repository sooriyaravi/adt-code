import React, { useState } from 'react';
import { render, screen, fireEvent } from '@testing-library/react';
import { WorkRangeCell } from './Production';

function Harness({ finishStart }) {
  const [row, setRow] = useState({key:'draft', startPage:'', endPage:''});
  return <><WorkRangeCell row={row} disabled={false} total={200}
    update={(_key, field, value)=>setRow(r=>({...r,[field]:value}))}
    finishStart={finishStart}/><button type="button">Outside</button></>;
}

test('range editor opens empty, then collapses to a range on outside click without saving', () => {
  const finishStart = jest.fn();
  render(<Harness finishStart={finishStart}/>);
  fireEvent.click(screen.getByRole('button', {name:'Edit page range: Enter range'}));
  const start = screen.getByLabelText('Start Page');
  const end = screen.getByLabelText('End Page');
  expect(start.value).toBe('');
  expect(end.value).toBe('');
  fireEvent.change(start,{target:{value:'1'}});
  fireEvent.change(end,{target:{value:'30'}});
  fireEvent.pointerDown(screen.getByRole('button',{name:'Outside'}));
  expect(screen.queryByLabelText('Start Page')).toBeNull();
  fireEvent.click(screen.getByRole('button',{name:'Edit page range: 1-30'}));
  expect(screen.getByLabelText('Start Page').value).toBe('1');
  expect(screen.getByLabelText('End Page').value).toBe('30');
});

test('moving from start to end does not close the range editor', () => {
  const finishStart = jest.fn();
  render(<Harness finishStart={finishStart}/>);
  fireEvent.click(screen.getByRole('button',{name:'Edit page range: Enter range'}));
  const start = screen.getByLabelText('Start Page');
  const end = screen.getByLabelText('End Page');
  fireEvent.blur(start,{relatedTarget:end});
  expect(finishStart).toHaveBeenCalledWith('draft');
  expect(screen.getByLabelText('End Page')).toBe(end);
});
