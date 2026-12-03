import {act, renderHook, waitFor} from '@testing-library/react';
import {afterEach, beforeEach, expect, it, vi} from 'vitest';
import {useApplicationBatchQueue} from './useApplicationBatchQueue';
import {batchAction, createApplicationBatch, getApplicationBatch, getApplicationBatches,
 previewApplicationBatch, type ApplicationBatch} from '../api/applicationBatchesApi';
vi.mock('../api/applicationBatchesApi', () => ({batchAction: vi.fn(), createApplicationBatch: vi.fn(),
 getApplicationBatch: vi.fn(), getApplicationBatches: vi.fn(), previewApplicationBatch: vi.fn()}));
function batch(id: number, applicationId: number): ApplicationBatch {
 return {id, state: 'RUNNING', items: [{id, applicationId, state: 'RUNNING'}]} as ApplicationBatch;
}
beforeEach(() => {
 vi.resetAllMocks();
 vi.mocked(getApplicationBatches).mockResolvedValue([]);
 vi.mocked(previewApplicationBatch).mockResolvedValue({selected: 1, eligible: 1} as never);
});
afterEach(() => vi.useRealTimers());
it('keeps owned applications out of selection without blocking eligible peers', async () => {
 vi.mocked(getApplicationBatches).mockResolvedValue([batch(11, 7)]);
 const {result} = renderHook(() => useApplicationBatchQueue(vi.fn(), vi.fn()));
 await waitFor(() => expect(result.current.activeBatch?.id).toBe(11));
 act(() => result.current.setSelectedBatchIds(new Set([7, 8])));
 await waitFor(() => expect(previewApplicationBatch).toHaveBeenCalledWith([8]));
 expect(result.current.selectedForBatch).toEqual([8]);
 expect(createApplicationBatch).not.toHaveBeenCalled();
});
it('starts one scoped batch despite overlapping clicks and keeps a single current batch view', async () => {
 const started = batch(12, 8);
 vi.mocked(createApplicationBatch).mockResolvedValue({...started, state: 'CREATED'});
 vi.mocked(batchAction).mockResolvedValue(started);
 const error = vi.fn(), message = vi.fn();
 const {result} = renderHook(() => useApplicationBatchQueue(error, message));
 act(() => result.current.setSelectedBatchIds(new Set([8])));
 await act(async () => { await Promise.all([result.current.startBatch(), result.current.startBatch()]); });
 expect(createApplicationBatch).toHaveBeenCalledExactlyOnceWith([8]);
 expect(batchAction).toHaveBeenCalledExactlyOnceWith(12, 'start');
 expect(result.current.activeBatch).toEqual(result.current.batches.find(value => value.id === 12));
 expect(result.current.selectedBatchIds.size).toBe(0);
});
it('ignores an old poll after the user selects another batch', async () => {
 vi.useFakeTimers();
 const first = batch(11, 7), second = batch(12, 8);
 vi.mocked(getApplicationBatches).mockResolvedValue([first, second]);
 let finish!: (value: ApplicationBatch) => void;
 vi.mocked(getApplicationBatch).mockReturnValue(new Promise(resolve => { finish = resolve; }));
 const {result} = renderHook(() => useApplicationBatchQueue(vi.fn(), vi.fn()));
 await act(async () => {});
 await act(async () => { vi.advanceTimersByTime(2000); });
 act(() => result.current.setActiveBatch(second));
 await act(async () => finish({...first, state: 'COMPLETED'}));
 expect(result.current.activeBatch?.id).toBe(12);
 expect(result.current.batches.find(value => value.id === 11)?.state).toBe('RUNNING');
});
it('keeps a successful current-batch read when the collection poll fails', async () => {
 vi.useFakeTimers();
 const first = batch(11, 7);
 vi.mocked(getApplicationBatches).mockResolvedValueOnce([first]).mockRejectedValue(new Error('Unavailable'));
 vi.mocked(getApplicationBatch).mockResolvedValue({...first, state: 'PAUSED'});
 const {result} = renderHook(() => useApplicationBatchQueue(vi.fn(), vi.fn()));
 await act(async () => {});
 await act(async () => { vi.advanceTimersByTime(2000); });
 expect(result.current.activeBatch?.state).toBe('PAUSED');
});
