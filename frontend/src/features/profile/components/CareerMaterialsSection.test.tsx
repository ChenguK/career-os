import {fireEvent,render,screen,waitFor} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {describe,it,expect,vi,beforeEach} from "vitest";
import CareerMaterialsSection from "./CareerMaterialsSection";
import {uploadCareerMaterial,setDefaultCareerMaterial,deactivateCareerMaterial,deleteCareerMaterial} from "../api/careerMaterialsApi";

vi.mock("../../../shared/api/apiClient",()=>({apiRequest:vi.fn()}));
vi.mock("../api/careerMaterialsApi",()=>({uploadCareerMaterial:vi.fn(),setDefaultCareerMaterial:vi.fn(),deactivateCareerMaterial:vi.fn(),deleteCareerMaterial:vi.fn(),careerMaterialDownloadUrl:(id:number)=>`/api/applicant-profile/materials/${id}/download`}));
const material={id:4,applicantProfileId:1,materialType:"RESUME" as const,displayName:"Operations Resume",originalFilename:"paid-resume.pdf",mimeType:"application/pdf",fileSize:2048,active:true,notes:null,targetJobFamily:"Operations",targetSeniority:"MID",versionLabel:"2026",profileDefault:false,createdAt:"2026-01-01T00:00:00Z",updatedAt:"2026-01-01T00:00:00Z"};

describe("CareerMaterialsSection",()=>{
 beforeEach(()=>vi.clearAllMocks());
 it("lists resume metadata and supports default and archive actions",async()=>{
  vi.mocked(setDefaultCareerMaterial).mockResolvedValue({...material,profileDefault:true});vi.mocked(deactivateCareerMaterial).mockResolvedValue({...material,active:false});
  const onChange=vi.fn().mockResolvedValue(undefined);const user=userEvent.setup();render(<CareerMaterialsSection materials={[material]} onChange={onChange}/>);
  expect(screen.getByText("Operations Resume")).toBeInTheDocument();expect(screen.getByRole("link",{name:"Download"})).toHaveAttribute("href","/api/applicant-profile/materials/4/download");
  await user.click(screen.getByRole("button",{name:"Set as default"}));expect(setDefaultCareerMaterial).toHaveBeenCalledWith(4);
  await user.click(screen.getByRole("button",{name:"Archive"}));expect(deactivateCareerMaterial).toHaveBeenCalledWith(4);
 });
 it("shows archived materials and delegates safe removal to the backend",async()=>{
  vi.mocked(deleteCareerMaterial).mockResolvedValue({bytes:"REMOVED"});
  const onChange=vi.fn().mockImplementation(()=>new Promise(()=>{}));const user=userEvent.setup();
  render(<CareerMaterialsSection materials={[{...material,active:false}]} onChange={onChange}/>);
  await user.click(screen.getByRole("button",{name:"Delete Permanently"}));
  expect(screen.getByRole("dialog",{name:"Permanently delete this résumé?"})).toBeVisible();
  await user.click(screen.getByRole("button",{name:"Cancel"}));
  expect(deleteCareerMaterial).not.toHaveBeenCalled();
  await user.click(screen.getByRole("button",{name:"Delete Permanently"}));
  await user.dblClick(screen.getByRole("button",{name:"Delete"}));
  expect(await screen.findByText("Résumé deleted.")).toBeVisible();
  expect(screen.queryByText("Operations Resume")).not.toBeInTheDocument();
  expect(deleteCareerMaterial).toHaveBeenCalledExactlyOnceWith(4);
  expect(onChange).toHaveBeenCalled();

 });
 it("keeps the résumé available when deletion fails",async()=>{
  vi.mocked(deleteCareerMaterial).mockRejectedValue(new Error("Delete failed"));
  const user=userEvent.setup();
  render(<CareerMaterialsSection materials={[material]} onChange={vi.fn()}/>);
  await user.click(screen.getByRole("button",{name:"Delete Permanently"}));
  await user.click(screen.getByRole("button",{name:"Delete"}));
  expect(await screen.findByRole("alert")).toHaveTextContent("Delete failed");
  expect(screen.getByText("Operations Resume")).toBeVisible();
  expect(screen.getByRole("button",{name:"Delete"})).toBeEnabled();
 });
 it("displays exact approved routing and expands titles by default only on request",async()=>{
  const routing={primaryFamily:"Software Engineering",additionalFamilies:["Technical Operations"],
    specialties:["Frontend Development"],titles:["React Developer","Web Engineer"],current:true};
  const user=userEvent.setup();
  const props={materials:[{...material,routing}],onChange:vi.fn()};
  const {rerender}=render(<CareerMaterialsSection {...props}/>);
  expect(screen.getByText("Software Engineering")).toBeVisible();
  expect(screen.getByText("Technical Operations")).toBeVisible();
  expect(screen.getByText("Frontend Development")).toBeVisible();
  const control=screen.getByText("Show all 2 approved titles");
  expect(control.closest("details")).not.toHaveAttribute("open");
  await user.click(control);
  expect(control.closest("details")).toHaveAttribute("open");
  expect(screen.getByText("React Developer")).toBeVisible();
  expect(screen.getByText("Web Engineer")).toBeVisible();
  await user.click(control);
  expect(control.closest("details")).not.toHaveAttribute("open");
  rerender(<CareerMaterialsSection {...props} materials={[{...material,active:false,routing:{...routing,specialties:[]}}]}/>);
  expect(screen.getByText("Historical approved job matches")).toBeVisible();
  expect(screen.queryByText("Specialties")).not.toBeInTheDocument();
  rerender(<CareerMaterialsSection {...props} materials={[{...material,routing:{...routing,current:false}}]}/>);
  expect(screen.getByText("Routing needs review")).toBeVisible();
  expect(screen.queryByText("React Developer")).not.toBeInTheDocument();
 });
 it("wraps nineteen saved titles in a separate disclosure for each résumé",async()=>{
  const titles=Array.from({length:19},(_,index)=>`Approved occupation ${index+1}`);
  const routing={primaryFamily:"Software Engineering",additionalFamilies:[],specialties:[],titles,current:true};
  const user=userEvent.setup();
  render(<CareerMaterialsSection materials={[{...material,routing},{...material,id:5,routing}]} onChange={vi.fn()}/>);
  const [first,second]=screen.getAllByText("Show all 19 approved titles");
  await user.click(first);
  expect(first.closest("details")).toHaveAttribute("open");
  expect(second.closest("details")).not.toHaveAttribute("open");
  const chips=first.closest("details")?.querySelectorAll(".resume-routing-chips > li");
  expect(Array.from(chips??[],chip=>chip.textContent)).toEqual(titles);
  expect(first.closest("details")?.querySelector("button, a")).toBeNull();
 });
 it("keeps record-management actions for a missing file",()=>{
  render(<CareerMaterialsSection materials={[{...material,active:false,fileAvailable:false}]} onChange={vi.fn()}/>);
  expect(screen.getByText("File unavailable")).toBeVisible();
  expect(screen.queryByRole("link",{name:"Download"})).not.toBeInTheDocument();
  expect(screen.getByRole("button",{name:"Delete Permanently"})).toBeEnabled();
  expect(screen.getByRole("button",{name:"Restore"})).toBeEnabled();
 });
 it("uploads only a chosen local resume to CareerOS",async()=>{
  vi.mocked(uploadCareerMaterial).mockResolvedValue(material);const onChange=vi.fn().mockResolvedValue(undefined);const user=userEvent.setup();render(<CareerMaterialsSection materials={[]} onChange={onChange}/>);
  const file=new File(["%PDF-1.7"],"resume.pdf",{type:"application/pdf"});await user.upload(screen.getByLabelText("Resume file"),file);expect(screen.getByLabelText("Display name")).toHaveValue("resume");
  fireEvent.submit(screen.getByRole("button",{name:"Upload resume"}).closest("form")!);
  await waitFor(()=>expect(uploadCareerMaterial).toHaveBeenCalledWith(file,expect.objectContaining({displayName:"resume"})));
  expect(await screen.findByText("Resume uploaded to CareerOS.")).toBeInTheDocument();
 });
});
