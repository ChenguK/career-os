import {act,fireEvent,render,screen} from "@testing-library/react";import userEvent from "@testing-library/user-event";import {beforeEach,describe,expect,it,vi} from "vitest";
import LocalNeedsYouPanel from "./LocalNeedsYouPanel";import {getNeedsYouPacket,reconcileNeedsYouPacket,submitNeedsYouPacket} from "../api/applicationsApi";
vi.mock("./ResumeSelection",()=>({default:()=>null}));
vi.mock("./ApplicationExecutionReview",()=>({default:()=> <section><h3>Employer upload is not available yet</h3><button disabled>Upload Documents & Continue</button></section>}));
vi.mock("../api/applicationsApi",()=>({getNeedsYouPacket:vi.fn(),reconcileNeedsYouPacket:vi.fn(),submitNeedsYouPacket:vi.fn(),saveHumanCoverLetter:vi.fn(),saveHumanReviewTask:vi.fn(),getNeedsYouCompletionQueue:vi.fn().mockResolvedValue([])}));
const packet={applicationId:2517,company:"Corporate Tools",role:"Software Engineer",state:"WAITING_FOR_USER_INPUT",preparationApprovalId:null,errors:[],items:[
 {taskId:165,kind:"HUMAN_ONLY_NARRATIVE" as const,requirementId:"principles",question:"Which principles resonate?",required:true,answerType:"TEXT",reusableAllowed:false,options:[],assistance:null,sources:{applicationId:2517,taskId:165,employerInstruction:"",allAiAssistanceProhibited:false,references:[{kind:"COMPANY_PRINCIPLE",title:"Level Up",text:"Official fact",sourceIdentity:"https://example.com/principles",materialId:null,digest:"a",extractionId:null,schemaVersion:null,startLine:null,endLine:null}]}},
 {taskId:166,kind:"APPLICANT_QUESTION" as const,requirementId:"essential",question:"Can you perform the essential functions?",required:true,answerType:"SINGLE_SELECT",reusableAllowed:false,options:[{externalOptionId:"yes-id",providerValue:"Yes",label:"Yes",displayOrder:0},{externalOptionId:"no-id",providerValue:"No",label:"No",displayOrder:1}],assistance:null,sources:{applicationId:2517,taskId:166,employerInstruction:"",allAiAssistanceProhibited:false,references:[{kind:"JOB_RESPONSIBILITY",title:"Responsibility",text:"Build software",sourceIdentity:"https://example.com/job",materialId:null,digest:"b",extractionId:null,schemaVersion:null,startLine:null,endLine:null}]}},
 {taskId:173,kind:"LOCAL_MATERIAL" as const,requirementId:"HUMAN_COVER_LETTER_PDF",question:"Cover letter",required:true,answerType:"PDF",reusableAllowed:false,options:[],assistance:null,sources:null}
]};
describe("LocalNeedsYouPanel",()=>{beforeEach(()=>{vi.clearAllMocks();vi.mocked(reconcileNeedsYouPacket).mockResolvedValue(packet);vi.mocked(submitNeedsYouPacket).mockResolvedValue({...packet,errors:["Cover letter is required"]});});
 it("writing waits normally; snapshot failure remains visible and recovery clears only refresh error",async()=>{
  vi.useFakeTimers();
  try {
   const waiting={...packet,items:[packet.items[2]],questionsComplete:true};
   vi.mocked(reconcileNeedsYouPacket).mockResolvedValue(waiting);
   vi.mocked(getNeedsYouPacket).mockResolvedValue(waiting);
   await act(async()=>{render(<LocalNeedsYouPanel applicationId={9354} onClose={vi.fn()}/>);});
   await act(async()=>{vi.advanceTimersByTime(1);});
   expect(screen.getByText(/Your cover letter still needs your review/)).toBeVisible();
   await act(async()=>{vi.advanceTimersByTime(5000);});
   expect(screen.queryByRole("alert")).not.toBeInTheDocument();
   vi.mocked(getNeedsYouPacket).mockRejectedValueOnce(new Error("HTTP 503 snapshot failure"));
   await act(async()=>{fireEvent(window,new Event("focus"));});
   expect(screen.getByRole("alert")).toHaveTextContent("couldn't refresh this step");
   expect(screen.getByRole("button",{name:"Open writing workspace"})).toBeVisible();
   await act(async()=>{vi.advanceTimersByTime(5000);});
   expect(screen.queryByRole("alert")).not.toBeInTheDocument();
   expect(reconcileNeedsYouPacket).toHaveBeenCalledOnce();
   expect(submitNeedsYouPacket).not.toHaveBeenCalled();
  }finally{vi.useRealTimers();}
 });
 it("never carries a previous question value into a numeric answer",async()=>{const user=userEvent.setup();
  const linkedin={...packet.items[0],kind:"APPLICANT_QUESTION" as const,requirementId:"linkedin",question:"LinkedIn Profile",sources:null};
  const python={...linkedin,taskId:167,requirementId:"python",question:"How many years of Python experience?",answerType:"NUMBER"};
  vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,items:[linkedin,python]});
  vi.mocked(submitNeedsYouPacket).mockResolvedValueOnce({...packet,items:[python],errors:[]}).mockResolvedValueOnce({...packet,items:[],errors:[],questionsComplete:true});
  render(<LocalNeedsYouPanel applicationId={2517} onClose={vi.fn()}/>);
  await user.type(await screen.findByLabelText("Your answer"),"https://linkedin.example/test");await user.click(screen.getByRole("button",{name:"Save & Continue"}));
  expect(await screen.findByRole("spinbutton")).toHaveValue(null);await user.type(screen.getByRole("spinbutton"),"2");await user.click(screen.getByRole("button",{name:"Save & Continue"}));
  expect(submitNeedsYouPacket).toHaveBeenLastCalledWith(2517,[expect.objectContaining({requirementId:"python",text:"2"})]);
 });
 it("saves one durable question at a time and advances without Start or provider controls",async()=>{const user=userEvent.setup();
  vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,totalQuestions:2,completedQuestions:0});
  vi.mocked(submitNeedsYouPacket).mockResolvedValueOnce({...packet,items:packet.items.slice(1),totalQuestions:2,completedQuestions:1,errors:[]});
  render(<LocalNeedsYouPanel applicationId={2517} onClose={vi.fn()}/>);
  expect(await screen.findByRole("status")).toHaveTextContent("Question 1 of 2");expect(screen.queryByRole("radio")).not.toBeInTheDocument();
  await user.type(screen.getByLabelText("Your answer"),"My own response");await user.click(screen.getByRole("button",{name:"Save & Continue"}));
  expect(submitNeedsYouPacket).toHaveBeenCalledWith(2517,[expect.objectContaining({requirementId:"principles",text:"My own response"})]);
  expect(await screen.findByRole("radio",{name:"Yes"})).toBeVisible();expect(screen.getByRole("status")).toHaveTextContent("Question 2 of 2");expect(screen.queryByRole("button",{name:"Start"})).not.toBeInTheDocument();
 });
 it("keeps validation errors at the current step",async()=>{const user=userEvent.setup();render(<LocalNeedsYouPanel applicationId={2517} onClose={vi.fn()}/>);await user.type(await screen.findByLabelText("Your answer"),"My response");await user.click(screen.getByRole("button",{name:"Save & Continue"}));expect(await screen.findByRole("alert")).toHaveTextContent("Cover letter is required");});
 it("does not auto-close when continuation reaches another applicant-owned authorization",async()=>{const closed=vi.fn(),user=userEvent.setup();const response={...packet,items:[],errors:[],questionsComplete:true,continuationAccepted:true,nextBoundary:{kind:"MATERIAL_UPLOAD_AUTHORITY",actionableUserWork:true,compactStatus:"Needs You: Provider Upload Approval"}};vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,items:[packet.items[1]]});vi.mocked(submitNeedsYouPacket).mockResolvedValue(response);vi.mocked(getNeedsYouPacket).mockResolvedValue(response);render(<LocalNeedsYouPanel applicationId={2517} onClose={closed}/>);await user.click(await screen.findByRole("radio",{name:"Yes"}));await user.click(screen.getByRole("button",{name:"Save & Continue"}));expect(await screen.findByRole("heading",{name:"Employer upload is not available yet"})).toBeVisible();expect(screen.queryByRole("button",{name:"Close now"})).toBeNull();expect(screen.queryByRole("button",{name:"Save & Continue"})).toBeNull();expect(screen.getByRole("button",{name:"Upload Documents & Continue"})).toBeDisabled();vi.useFakeTimers();try{await act(async()=>{await vi.advanceTimersByTimeAsync(10000);});expect(closed).not.toHaveBeenCalled();}finally{vi.useRealTimers();}});
 it("shows completion and automatic continuation after the last saved question",async()=>{const user=userEvent.setup();const closed=vi.fn();
  vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,items:[packet.items[1]],totalQuestions:4,completedQuestions:3});
  vi.mocked(submitNeedsYouPacket).mockResolvedValue({...packet,items:[],totalQuestions:4,completedQuestions:4,questionsComplete:true,continuationAccepted:true,continuationMessage:"Required questions complete. CareerOS resumed your batch.",errors:[]});
  render(<LocalNeedsYouPanel applicationId={2517} onClose={closed}/>);await user.click(await screen.findByRole("radio",{name:"Yes"}));vi.useFakeTimers();try{await act(async()=>{fireEvent.click(screen.getByRole("button",{name:"Save & Continue"}));});expect(screen.getByRole("status")).toHaveTextContent("Answer saved");expect(screen.getByText("This controller will close in 10 seconds.")).toBeVisible();expect(closed).not.toHaveBeenCalled();await act(async()=>{await vi.advanceTimersByTimeAsync(10000);});expect(closed).toHaveBeenCalledOnce();}finally{vi.useRealTimers();}
 });
 it("keeps the controller open if saving succeeds but continuation fails",async()=>{vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,items:[packet.items[1]]});vi.mocked(submitNeedsYouPacket).mockResolvedValue({...packet,items:[],questionsComplete:true,continuationAccepted:false,errors:["Answer saved, but CareerOS could not confirm automatic continuation."]});const closed=vi.fn(),user=userEvent.setup();render(<LocalNeedsYouPanel applicationId={2517} onClose={closed}/>);await user.click(await screen.findByRole("radio",{name:"Yes"}));await user.click(screen.getByRole("button",{name:"Save & Continue"}));expect(await screen.findByRole("alert")).toHaveTextContent("Answer saved, but CareerOS could not confirm automatic continuation");expect(screen.queryByText("Answer saved",{exact:true})).not.toBeInTheDocument();expect(closed).not.toHaveBeenCalled();});
 it("exposes an editable first suggestion and specific missing facts",async()=>{
  const assistance={taskId:166,employerQuestion:"Question",mode:"FULL_AI_ASSISTANCE" as const,employerInstruction:null,suggestion:"First generated version",relevantFacts:["Verified fact"],jobContext:["Official job fact"],ideaPrompts:[],disclosureReminder:null,insufficientContext:false,missingFacts:["Experience ranking is not verified"],writingSource:"Existing CareerOS template",draftId:5};
  vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,items:[{...packet.items[0],kind:"APPLICANT_QUESTION",assistance}]});
  render(<LocalNeedsYouPanel applicationId={2517} onClose={vi.fn()}/>);expect(await screen.findByLabelText("Your answer")).toHaveValue("First generated version");expect(screen.getByText("Experience ranking is not verified")).toBeVisible();
 });
 it("retains the PDF material step after questions",async()=>{const user=userEvent.setup();vi.mocked(reconcileNeedsYouPacket).mockResolvedValue({...packet,items:[packet.items[2]],questionsComplete:true});render(<LocalNeedsYouPanel applicationId={2517} onClose={vi.fn()}/>);expect(await screen.findByRole("button",{name:"Open writing workspace"})).toBeVisible();await user.click(screen.getByText("Already have a finished PDF?"));expect(screen.getByLabelText("Cover letter PDF")).toHaveAttribute("accept","application/pdf,.pdf");});
});

vi.mock("../../questions/questionReviewApi",()=>({getQuestionReview:vi.fn().mockResolvedValue({applicationId:1,company:"Fixture",role:"Engineer",items:[],approved:0,skipped:0,unresolved:0,historicalUncertain:false})}));
