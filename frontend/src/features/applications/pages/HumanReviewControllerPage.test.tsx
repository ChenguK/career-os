import {act,render,screen} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {MemoryRouter} from "react-router-dom";
import {beforeEach,describe,expect,it,vi} from "vitest";
import HumanReviewControllerPage from "./HumanReviewControllerPage";
import {getApplicationBatch,setBatchHumanAvailability} from "../api/applicationBatchesApi";
import {getApplications,getHumanReviewTasks,reconcileHumanReviewQueue} from "../api/applicationsApi";

vi.mock("../api/applicationBatchesApi",()=>({getApplicationBatch:vi.fn(),setBatchHumanAvailability:vi.fn()}));
vi.mock("../api/applicationsApi",()=>({getApplications:vi.fn(),getHumanReviewTasks:vi.fn(),reconcileHumanReviewQueue:vi.fn()}));
vi.mock("../components/LocalNeedsYouPanel",()=>({default:({applicationId}:{applicationId:number})=><div>Local packet {applicationId}</div>}));
vi.mock("../components/HumanReviewPanel",()=>({default:({applicationId,taskId}:{applicationId:number;taskId?:number})=><div>Provider review {applicationId} task {taskId}</div>}));

const localTask={id:165,applicationId:2517,batchId:null,category:"REVIEW_GENERATED_WRITTEN_RESPONSE",compactStatus:"QUESTION" as const,explanation:"Question",state:"PENDING" as const,externalControlId:"principles",preparationSessionId:2907,taskKind:"HUMAN_ONLY_NARRATIVE" as const};

describe("HumanReviewControllerPage",()=>{
  it("routes from resolved local work to the new provider boundary instead of sticking to the old task",async()=>{vi.useFakeTimers();try{const provider={...localTask,id:999,category:"FINAL_APPLICATION_REVIEW",compactStatus:"REVIEW" as const,externalControlId:null,taskKind:"FINAL_REVIEW" as const};vi.mocked(getHumanReviewTasks).mockResolvedValue([localTask]);await act(async()=>{render(<MemoryRouter initialEntries={["/human-review-controller?applicationId=2517&taskId=165"]}><HumanReviewControllerPage/></MemoryRouter>);});expect(screen.getByText("Local packet 2517")).toBeVisible();vi.mocked(getHumanReviewTasks).mockResolvedValue([{...localTask,state:"RESOLVED"},provider]);await act(async()=>{await vi.advanceTimersByTimeAsync(1000);});expect(screen.getByText("Provider review 2517 task")).toBeVisible();expect(screen.queryByText("Local packet 2517")).toBeNull();}finally{vi.useRealTimers();}});
  beforeEach(()=>{vi.clearAllMocks();vi.mocked(getApplications).mockResolvedValue([{id:2517,companyName:"Corporate Tools",positionTitle:"Software Engineer"}] as never);vi.mocked(reconcileHumanReviewQueue).mockResolvedValue(localTask);vi.mocked(getHumanReviewTasks).mockResolvedValue([localTask]);});
  it("manual tracker entry bypasses availability and opens the exact local packet",async()=>{render(<MemoryRouter initialEntries={["/human-review-controller?applicationId=2517"]}><HumanReviewControllerPage/></MemoryRouter>);expect(await screen.findByText("Local packet 2517")).toBeVisible();expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();expect(setBatchHumanAvailability).not.toHaveBeenCalled();});
  it("targets the exact lifecycle-owned provider task from the tracker click",async()=>{const historical={...localTask,id:410,compactStatus:"CAPTCHA" as const,taskKind:"CAPTCHA" as const,externalControlId:null};const current={...historical,id:531};vi.mocked(getHumanReviewTasks).mockResolvedValue([historical,current]);render(<MemoryRouter initialEntries={["/human-review-controller?applicationId=2517&taskId=531"]}><HumanReviewControllerPage/></MemoryRouter>);expect(await screen.findByText("Provider review 2517 task 531")).toBeVisible();expect(screen.queryByText("Provider review 2517 task 410")).not.toBeInTheDocument();});
  it("batch entry retains the ten-second availability gate and Yes expands the packet",async()=>{vi.mocked(getApplicationBatch).mockResolvedValue({id:88,humanAvailabilityMode:"ASK_EACH_TIME",items:[{applicationId:2517,state:"WAITING_FOR_HUMAN",compactReason:"QUESTION"}]} as never);vi.mocked(setBatchHumanAvailability).mockResolvedValue({} as never);render(<MemoryRouter initialEntries={["/human-review-controller?batchId=88"]}><HumanReviewControllerPage/></MemoryRouter>);expect(await screen.findByRole("alertdialog")).toHaveTextContent("Are you there");await userEvent.click(screen.getByRole("button",{name:"Yes"}));expect(await screen.findByText("Local packet 2517")).toBeVisible();expect(setBatchHumanAvailability).toHaveBeenCalledWith(88,"YES");});
});
