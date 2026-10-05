package com.chengukargbo.careeros.writing;

import java.util.Objects;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

/** No approval of an ancestor may authorize a document from its edited successor. */
final class WritingApprovalPolicy {
 private WritingApprovalPolicy() {}
 static void render(WritingRevision revision) {
  if(revision.getStatus()!=WritingRevision.Status.APPROVED)
   throw new BusinessValidationException("Use this draft to approve its wording before generating a document");
 }
 static void select(WritingRevision current,WritingRevision artifactRevision) {
  render(current);
  if(!Objects.equals(current.getId(),artifactRevision.getId()))
   throw new BusinessValidationException("This document belongs to an older writing revision. Generate a document from the current approved revision");
 }
}
