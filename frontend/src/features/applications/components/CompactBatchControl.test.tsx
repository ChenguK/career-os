import {fireEvent,render,screen} from "@testing-library/react";
import {expect,test,vi} from "vitest";
import CompactBatchControl from "./CompactBatchControl";
import type {ApplicationBatch} from "../api/applicationBatchesApi";
test("start transforms into compact exclusive counts and queue access, then permits a new batch",()=>{
 const props={batches:[],onSelect:vi.fn(),onAction:vi.fn(),onQueue:vi.fn(),onStart:vi.fn(),startDisabled:false,selected:2};const view=render(<CompactBatchControl {...props} batch={null}/>);fireEvent.click(screen.getByRole("button",{name:"Start Application Batch (2)"}));expect(props.onStart).toHaveBeenCalledOnce();
 const batch={id:1,state:"RUNNING",progress:{total:4,completed:1,submitted:0,skipped:0,blocked:0,failed:1},items:[{state:"WAITING_FOR_HUMAN",nextBoundary:{actionableUserWork:true}},{state:"RUNNING",nextBoundary:{actionableUserWork:false}}]} as ApplicationBatch;
 view.rerender(<CompactBatchControl {...props} batch={batch}/>);expect(screen.getByRole("status")).toHaveTextContent("Processed 1 · Needs You 1 · Remaining 1 · Failed 1");expect(screen.queryByRole("button",{name:/Start Application Batch/})).toBeNull();expect(screen.queryByRole("heading",{name:"Application Batch"})).toBeNull();fireEvent.click(screen.getByRole("button",{name:"Review Needs You queue"}));expect(props.onQueue).toHaveBeenCalledOnce();
 view.rerender(<CompactBatchControl {...props} batch={{...batch,state:"COMPLETED"}}/>);expect(screen.getByRole("button",{name:/Start Application Batch/})).toBeVisible();
});
test("terminal failed and processed items are not also counted as Needs You",()=>{const batch={id:1,state:"FAILED",progress:{total:2,completed:1,submitted:0,skipped:0,blocked:0,failed:1},items:[{state:"FAILED",nextBoundary:{actionableUserWork:true}},{state:"COMPLETED",nextBoundary:{actionableUserWork:true}}]} as ApplicationBatch;render(<CompactBatchControl batch={batch} batches={[]} onSelect={vi.fn()} onAction={vi.fn()} onQueue={vi.fn()} onStart={vi.fn()} startDisabled selected={0}/>);expect(screen.getByRole("status")).toHaveTextContent("Processed 1 · Needs You 0 · Remaining 0 · Failed 1");});
