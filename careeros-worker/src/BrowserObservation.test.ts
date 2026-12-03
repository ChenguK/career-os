import {afterAll, beforeAll, expect, it} from 'vitest';
import {chromium, type Browser, type Page} from 'playwright';
import {observeBrowser, inspectSharedHumanChallenge, inspectionLoginAction, inspectionChallengeOrigin} from './BrowserObservation.js';
import {GenericHtmlAdapter} from './adapters/GenericHtmlAdapter.js';
import {AshbyAdapter} from './adapters/AshbyAdapter.js';
import {GreenhouseAdapter} from './adapters/GreenhouseAdapter.js';
import {runContinuousSupervisedApplicationSession} from './ContinuousSupervisedApplicationSession.js';
import type {AtsAdapter} from './adapters/AtsAdapter.js';

let browser: Browser;
beforeAll(async () => { browser = await chromium.launch({headless: false}); });
afterAll(async () => { await browser?.close(); });

async function fixture(html: string, run: (page: Page) => Promise<void>, frameHtml = '<input type="checkbox" aria-label="I am human">') {
  const context = await browser.newContext();
  await context.route('**/*', route => route.fulfill({contentType: 'text/html', body: frameHtml}));
  const page = await context.newPage();
  try { await page.setContent(html); await run(page); } finally { await context.close(); }
}

it.each([
  '<iframe title="reCAPTCHA" src="https://www.google.com/recaptcha/api2/anchor"></iframe>',
  '<iframe title="Interactive challenge" src="https://www.recaptcha.net/recaptcha/api2/bframe"></iframe>',
  '<iframe title="hCaptcha" src="https://newassets.hcaptcha.com/captcha/v1"></iframe>',
  '<iframe title="Widget containing a Cloudflare security challenge" src="https://challenges.cloudflare.com/turnstile/v0"></iframe>',
  '<title>Just a moment...</title><div id="challenge-stage">Checking connection</div>',
  '<h1>Verify you are human</h1>',
])('observes an active verification presentation from visible evidence: %s', async html => {
  await fixture(html, async page => {
    const observation = await observeBrowser(page);
    expect(observation.condition).toBe('VERIFICATION');
    expect(observation.signals).not.toHaveLength(0);
    for (const adapter of [new GenericHtmlAdapter(), new AshbyAdapter(), new GreenhouseAdapter()]) {
      expect(await adapter.inspectHumanChallenge(page)).toBe('HUMAN_CHALLENGE_PRESENT');
    }
    expect(JSON.stringify(observation)).not.toContain('https:');
  });
});

it.each([
  '<script src="https://www.google.com/recaptcha/api.js"></script><form><input></form>',
  '<div hidden><iframe title="reCAPTCHA" src="https://www.google.com/recaptcha/api2/anchor"></iframe></div><form><input></form>',
  '<div class="g-recaptcha" data-sitekey="inactive"></div><form><input></form>',
  '<textarea name="g-recaptcha-response" hidden></textarea><form><input></form>',
  '<a href="/login">Log in</a><form><input></form>',
])('does not mistake inactive markup or an ordinary login link for a challenge: %s', async html => {
  await fixture(html, async page => { expect((await observeBrowser(page)).condition).toBe('AVAILABLE'); });
});

it.each(['<div role="checkbox" aria-checked="true">Verified</div>', '<div role="status">Success!</div>'])('distinguishes a solved widget without reading its token: %s', async frame => {
  await fixture('<iframe title="reCAPTCHA" src="https://www.google.com/recaptcha/api2/anchor"></iframe>', async page => {
    expect(await inspectSharedHumanChallenge(page)).toBe('NO_HUMAN_CHALLENGE');
  }, frame);
});

it('does not mistake a selected challenge image for completed verification', async () => {
  await fixture('<iframe title="reCAPTCHA challenge" src="https://www.google.com/recaptcha/api2/bframe"></iframe>', async page => {
    expect((await observeBrowser(page)).condition).toBe('VERIFICATION');
  }, '<div role="checkbox" aria-checked="true" aria-label="Image 1">Selected image</div>');
});

it('does not let one solved widget clear a different unresolved challenge', async () => {
  await fixture('<iframe title="reCAPTCHA" src="https://www.google.com/recaptcha/api2/anchor"></iframe><iframe title="Verification challenge" src="https://fixture.invalid/challenge"></iframe>', async page => {
    expect((await observeBrowser(page)).condition).toBe('VERIFICATION');
  }, '<div role="checkbox" aria-checked="true">Verified</div>');
});

it('observes delayed verification at the next existing checkpoint', async () => {
  await fixture('<form><input></form>', async page => {
    expect((await observeBrowser(page)).condition).toBe('AVAILABLE');
    await page.evaluate(() => { document.body.innerHTML = '<h1>Verify you are human</h1>'; });
    expect((await observeBrowser(page)).condition).toBe('VERIFICATION');
  });
});

it.each([
  ['<form><input type="password"></form>', {}, 'AUTHENTICATION'],
  ['<h1>Security check</h1>', {}, 'POSSIBLE_VERIFICATION'],
  ['<h1>Forbidden</h1>', {navigationStatus: 403}, 'NAVIGATION_FAILED'],
  ['<h1>Not found</h1>', {navigationStatus: 404}, 'INVALID_DESTINATION'],
  ['<form><input></form>', {destinationMismatch: true}, 'IDENTITY_MISMATCH'],
  ['<h1>This position has been closed</h1>', {}, 'CLOSED'],
  ['<div>Unknown page</div>', {}, 'UNRECOGNIZED'],
] as const)('keeps distinct browser conditions: %s', async (html, context, expected) => {
  await fixture(html, async page => { expect((await observeBrowser(page, context)).condition).toBe(expected); });
});

it('reports a lost browser accurately', async () => {
  const page = await browser.newPage(); await page.close();
  expect((await observeBrowser(page)).condition).toBe('DISCONNECTED');
});

it.each(['initial', 'post-fill', 'post-upload', 'repeat', 'expired', 'changed', 'uncertain-upload'] as const)(
  'retains a real headed page and resumes only verified authorized work: %s', async stage => {
    const context = await browser.newContext();
    const source = 'https://browser-fixture.example/application';
    await context.route('**/*', route => route.fulfill({contentType:'text/html', body:
      '<form><label>Name<input id="name"></label><button type="button" id="submit" onclick="this.disabled=true;document.body.dataset.submitted=\'yes\'">Submit</button></form>'}));
    let currentPage: Page | undefined;
    let restores = 0, uploads = 0, submissions = 0, handbacks = 0;
    let retainedContext: ReturnType<Page['context']> | undefined;
    const challenge = async (page: Page) => page.evaluate(() => {
      const heading = document.createElement('h1'); heading.dataset.captchaChallenge = 'active';
      heading.textContent = 'Verify you are human'; document.body.append(heading);
    });
    const adapter: AtsAdapter = {provider:'SYNTHETIC', canHandle:url => url.origin === new URL(source).origin,
      capabilities:{observation:{openApplicationForm:async () => {}, inspectIdentity:async () => ({normalizedFormUrl:source,externalFormKey:'fixture:application'}), collectObservation:async () => ({questions:[],materialRequirements:[]})},
        humanChallenge:{inspectHumanChallenge:inspectSharedHumanChallenge},
        requiredStateVerification:{inspectRequiredState:async page => ({controls:[{externalId:'name',required:true,satisfied:(await page.locator('#name').inputValue())==='Approved Fixture',kind:'FIELD'}], optionalUnansweredIds:[], finalizationState:'ENABLED'})}}};
    const outcome = runContinuousSupervisedApplicationSession({normalizedFormUrl:source,adapters:[adapter],
      launchHeadedBrowser:async () => ({newContext:async () => context,close:async () => {}} as unknown as Browser),
      requiredExternalIds:['name'],optionalExternalIds:[],holdForFinalReview:false,
      onProviderPageReady:async page => {currentPage=page;retainedContext=page.context();if(stage==='initial'||stage==='repeat'||stage==='expired'||stage==='changed')await challenge(page);},
      executeTextRestoration:async page => {restores++;await page.locator('#name').fill('Approved Fixture');if(stage==='post-fill')await challenge(page);},
      executeSingleFileUpload:async page => {uploads++;if(stage==='post-upload'||stage==='uncertain-upload')await challenge(page);if(stage==='uncertain-upload')throw new Error('Uncertain upload result');},
      onHumanChallengeReady:async page => {expect(page).toBe(currentPage);expect(page.context()).toBe(retainedContext);},
      waitForContinue:async () => {handbacks++;if(stage!=='repeat'||handbacks>1)await currentPage!.locator('[data-captcha-challenge]').evaluate(element => element.remove());return 'CONTINUE';},
      revalidateAuthorization:async () => {if(stage==='expired'||stage==='changed')throw new Error(`Authorization ${stage}`);},
      onReadyForFinalization:async page => {submissions++;await page.locator('#submit').click();expect(await page.locator('body').getAttribute('data-submitted')).toBe('yes');},
    });
    try {
      if(stage==='uncertain-upload') {
        await expect(outcome).rejects.toThrow('Uncertain upload result');
        expect([restores,uploads,submissions,handbacks]).toEqual([1,1,0,1]);
      } else if(stage==='expired'||stage==='changed') {
        await expect(outcome).rejects.toThrow(`Authorization ${stage}`);
        expect(restores+uploads+submissions).toBe(0);
      } else {
        await outcome;expect([restores,uploads,submissions]).toEqual([1,1,1]);
        expect(handbacks).toBe(stage==='repeat'?2:1);
      }
    } finally {await context.close();}
  },
);

// Authentication assistance must never widen read-only access to application mutations.
it.each([
 ['https://www.google.com/recaptcha/api2/anchor', 'https://www.google.com'],
 ['https://assets.hcaptcha.com/captcha', 'https://assets.hcaptcha.com'],
 ['https://challenges.cloudflare.com/turnstile/v0', 'https://challenges.cloudflare.com'],
 ['https://www.google.com/application', null],
 ['https://hcaptcha.com.attacker.example/captcha', null],
 ['http://hcaptcha.com/captcha', null],
 ['https://user:secret@hcaptcha.com/captcha', null],
])('restricts challenge destination %s', (url, expected) => {
 expect(inspectionChallengeOrigin(url)).toBe(expected);
});
it.each([
 ['<form action="/login"><input type="password"><button>Sign in</button></form>', 'https://fixture.example/login'],
 ['<form action="https://other.example/login"><input type="password"><button>Sign in</button></form>', null],
 ['<form action="/login"><input type="password"><input type="file"><button>Sign in</button></form>', null],
 ['<form action="/login"><input type="password"><textarea></textarea><button>Sign in</button></form>', null],
 ['<form><input type="password"><button>Sign in</button><button>Log in</button></form>', null],
])('requires one unambiguous same-origin login form: %s', async (html, expected) => {
 await fixture(html, async page => {
  await page.goto('https://fixture.example/');
  await page.setContent(html);
  expect(await inspectionLoginAction(page)).toBe(expected);
 });
});
