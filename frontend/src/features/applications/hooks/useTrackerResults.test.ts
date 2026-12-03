import {act, renderHook, waitFor} from '@testing-library/react';
import {beforeEach, expect, it, vi} from 'vitest';
import {getApplicationTracker} from '../api/applicationsApi';
import type {ApplicationTrackerPage, ApplicationTrackerQuery, ApplicationTrackerRow} from '../types/applicationTracker';
import {useTrackerResults} from './useTrackerResults';
vi.mock('../api/applicationsApi',()=>({getApplicationTracker:vi.fn()}));
const row = (id:number) => ({jobOpportunityId:id,applicationId:id,positionTitle:'Fixture '+id}) as ApplicationTrackerRow;
const page = (id:number):ApplicationTrackerPage => ({content:[row(id)],page:0,size:25,totalRows:1,totalPages:1});
beforeEach(()=>vi.resetAllMocks());
it('keeps the current filter result when an older request finishes later',async()=>{
 let old!:(value:ApplicationTrackerPage)=>void;
 vi.mocked(getApplicationTracker).mockReturnValueOnce(new Promise(resolve=>{old=resolve;})).mockResolvedValue(page(2));
 const onPage=vi.fn(),onError=vi.fn();
 const {result,rerender}=renderHook(({query}:{query:ApplicationTrackerQuery})=>useTrackerResults(query,0,onPage,onError),
  {initialProps:{query:{search:'first'}}});
 await waitFor(()=>expect(getApplicationTracker).toHaveBeenCalledOnce());
 rerender({query:{search:'second'}});
 await waitFor(()=>expect(result.current.trackerRows[0]?.applicationId).toBe(2));
 await act(async()=>old(page(1)));
 expect(result.current.trackerRows[0].applicationId).toBe(2);
 expect(onError).not.toHaveBeenCalled();
});
it('clamps a post-mutation refresh to the last remaining page through the same loader',async()=>{
 vi.mocked(getApplicationTracker).mockResolvedValueOnce(page(1));
 const onPage=vi.fn(),onError=vi.fn(),query={page:0};
 const {result}=renderHook(()=>useTrackerResults(query,0,onPage,onError));
 await waitFor(()=>expect(result.current.isTrackerLoading).toBe(false));
 vi.mocked(getApplicationTracker).mockResolvedValueOnce({...page(1),page:2,totalPages:2})
  .mockResolvedValueOnce({...page(3),page:1,totalPages:2});
 await act(async()=>result.current.loadTracker({page:2}));
 expect(getApplicationTracker).toHaveBeenLastCalledWith({page:1});
 expect(result.current.trackerRows[0].applicationId).toBe(3);
 expect(onPage).toHaveBeenLastCalledWith(1);
});
it('preserves loaded rows on refresh failure and ignores responses after unmount',async()=>{
 vi.mocked(getApplicationTracker).mockResolvedValueOnce(page(1));
 const onPage=vi.fn(),onError=vi.fn(),query={page:0};
 const {result,unmount}=renderHook(()=>useTrackerResults(query,0,onPage,onError));
 await waitFor(()=>expect(result.current.isTrackerLoading).toBe(false));
 vi.mocked(getApplicationTracker).mockRejectedValueOnce(new Error('Temporarily unavailable'));
 await act(async()=>result.current.loadTracker(query));
 expect(result.current.trackerRows[0].applicationId).toBe(1);
 expect(onError).toHaveBeenCalledWith('Temporarily unavailable');
 let finish!:(value:ApplicationTrackerPage)=>void;
 vi.mocked(getApplicationTracker).mockReturnValueOnce(new Promise(resolve=>{finish=resolve;}));
 let pending!:Promise<void>;
 act(()=>{pending=result.current.loadTracker(query);});
 onPage.mockClear();unmount();
 await act(async()=>{finish(page(2));await pending;});
 expect(onPage).not.toHaveBeenCalled();
});
