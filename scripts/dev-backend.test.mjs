import { test } from 'node:test';
import assert from 'node:assert/strict';
import { localBackendEnvironment } from './dev-backend.mjs';
test('backend-only allowlist, no evaluation, and external precedence',()=>{
 const env=localBackendEnvironment('CAREEROS_INTELLIGENCE_PROVIDER=GROQ\nCAREEROS_INTELLIGENCE_GROQ_MODEL="model-one"\nVITE_SECRET=excluded\nPATH=excluded\nCAREEROS_INTELLIGENCE_LITERAL=$(not-executed)',{CAREEROS_INTELLIGENCE_GROQ_MODEL:'external-model'});
 assert.equal(env.CAREEROS_INTELLIGENCE_PROVIDER,'GROQ');assert.equal(env.CAREEROS_INTELLIGENCE_GROQ_MODEL,'external-model');assert.equal(env.VITE_SECRET,undefined);assert.equal(env.PATH,undefined);assert.equal(env.CAREEROS_INTELLIGENCE_LITERAL,'$(not-executed)');
});
