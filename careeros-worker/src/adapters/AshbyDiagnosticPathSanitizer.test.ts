import {describe,expect,it} from "vitest";
import {sanitizeDiagnosticPath} from "./AshbyUploadCompletionDiagnostic.js";

describe("Ashby diagnostic path sanitizer",()=>{
  it.each([
    "private.pdf","Chengu_Kargbo_Resume_2026.pdf","secret.docx","candidate-photo.JPG",
    "portfolio.final.v3.pdf","archive.tar.gz","resume.doc","document.txt","photo.jpg",
    "image.jpeg","asset.png","archive.zip","resume.final.pdf","candidate_resume_2026.docx",
    "my.resume.v2.pdf","upload.tar.gz","PRIVATE.PDF",
  ])("redacts filename-like segment %s",filename=>{
    const result=sanitizeDiagnosticPath(`/api/candidate/${filename}`);
    expect(result).toBe("/api/candidate/:file");
    expect(result.toLowerCase()).not.toContain(filename.toLowerCase());
  });

  it("removes query and fragment sentinels before evidence persistence",()=>{
    const url=new URL("https://jobs.ashbyhq.com/api/candidate/private.pdf?token=secret&filename=resume.pdf#applicant-email");
    const result=sanitizeDiagnosticPath(url.pathname);
    expect(result).toBe("/api/candidate/:file");
    for(const sentinel of ["secret","resume.pdf","applicant-email","?","#"])expect(result).not.toContain(sentinel);
  });

  it.each(["/api/upload","/api/file","/api/attachment","/applications/create","/v1/upload",
    "/api/candidate-draft","/.well-known","/v1.2","/api.json"])("preserves safe route structure %s",path=>{
      expect(sanitizeDiagnosticPath(path)).toBe(path);
    });

  it.each([
    ["/api/candidate/12345","/api/candidate/:id"],
    ["/api/candidate/550e8400-e29b-41d4-a716-446655440000","/api/candidate/:id"],
    ["/api/candidate/abc123def456ghi789","/api/candidate/:id"],
    [`/api/candidate/${"a".repeat(49)}`,"/api/candidate/:id"],
  ])("preserves opaque identifier normalization for %s",(input,expected)=>{
    expect(sanitizeDiagnosticPath(input)).toBe(expected);
  });
});
