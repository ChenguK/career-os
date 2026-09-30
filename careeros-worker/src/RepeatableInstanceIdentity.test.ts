import {expect,it} from "vitest";
import {deriveCompositeInstanceIdentity,type CompositeInstanceIdentityAttestation} from "./RepeatableInstanceIdentity.js";

const attestation:CompositeInstanceIdentityAttestation={adapterIdentity:"FIXTURE",adapterVersion:"v1",providerNamespace:"fixture",
  externalGroupId:"projects",childIdentityPattern:"^provider-project-(?<instance>[a-z][a-z0-9-]+)-(?<field>title|url)$",requiredFieldKeys:["title","url"]};

it("derives a provider composite from stable child identities independent of DOM order",()=>{
  const a=deriveCompositeInstanceIdentity(attestation,["provider-project-alpha-url","provider-project-alpha-title"]);
  const rerendered=deriveCompositeInstanceIdentity(attestation,["provider-project-alpha-title","provider-project-alpha-url"]);
  expect(a.instanceIdentity).toBe("fixture:projects:alpha");expect(rerendered).toEqual(a);
});
it("keeps multiple provider instances distinct across reorder, insertion, deletion, recovery, and fresh observation",()=>{
  const alpha=deriveCompositeInstanceIdentity(attestation,["provider-project-alpha-title","provider-project-alpha-url"]);
  const beta=deriveCompositeInstanceIdentity(attestation,["provider-project-beta-url","provider-project-beta-title"],new Set([alpha.instanceIdentity]));
  const gamma=deriveCompositeInstanceIdentity(attestation,["provider-project-gamma-title","provider-project-gamma-url"],new Set([alpha.instanceIdentity,beta.instanceIdentity]));
  expect([gamma,alpha,beta].map(x=>x.providerInstanceKey).sort()).toEqual(["alpha","beta","gamma"]);
  expect(deriveCompositeInstanceIdentity(attestation,["provider-project-beta-title","provider-project-beta-url"]).instanceIdentity).toBe(beta.instanceIdentity);
});
it.each([
  ["array index",["projects[0][title]","projects[0][url]"],"COMPOSITE_CHILD_IDENTITY_POSITIONAL_OR_UNSTABLE"],
  ["numeric token",["provider-project-0-title","provider-project-0-url"],"COMPOSITE_CHILD_IDENTITY_POSITIONAL_OR_UNSTABLE"],
  ["mixed instances",["provider-project-alpha-title","provider-project-beta-url"],"COMPOSITE_INSTANCE_KEY_AMBIGUOUS"],
  ["missing component",["provider-project-alpha-title"],"COMPOSITE_INSTANCE_COMPONENT_MISSING"],
] as const)("rejects %s",(_case,ids,error)=>expect(()=>deriveCompositeInstanceIdentity(attestation,ids)).toThrow(error));
it("rejects collisions instead of binding two instances to one provider key",()=>expect(()=>deriveCompositeInstanceIdentity(attestation,["provider-project-alpha-title","provider-project-alpha-url"],new Set(["fixture:projects:alpha"]))).toThrow("COMPOSITE_INSTANCE_IDENTITY_COLLISION"));
