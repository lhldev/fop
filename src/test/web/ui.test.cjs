// Development-only regression: no browser dependencies are shipped with the app.
const {chromium} = require(process.env.FOP_PLAYWRIGHT_MODULE || 'playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {spawn} = require('node:child_process');
const root = path.resolve(__dirname, '../../..');
const temporary = fs.mkdtempSync(path.join(os.tmpdir(), 'campus-ledger-ui-'));
const month = new Date().toLocaleDateString('sv-SE').slice(0,7);
const port = 18091;
const url = 'http://127.0.0.1:' + port;
let server, browser;
const errors = [];
fs.mkdirSync(path.join(root,'build'), {recursive:true});
async function startServer() {
  server = spawn('java', ['-Dfile.encoding=UTF-8', '-Dfop.port=' + port, '-cp',
    path.resolve(root, process.env.FOP_TEST_CLASSES || 'out') + path.delimiter + path.join(root,'src/main/resources'), 'my.um.fop.Main'],
    {cwd:temporary, env:{...process.env, FOP_DATA_DIR:temporary, FOP_KNOWLEDGE_DIR:path.join(root,'knowledge'), ILMU_API_KEY:''}, stdio:'ignore'});
  for (let i=0; i<100; i++) {
    try { if ((await fetch(url + '/api/health')).ok) return; } catch (_) {}
    await new Promise(resolve => setTimeout(resolve,100));
  }
  throw new Error('Test Java server did not start.');
}
async function stopServer() {
  if (server && server.exitCode === null) {
    const exited = new Promise(resolve => server.once('exit',resolve));
    server.kill();
    await exited;
  }
}
async function checkText(page, selector, text) {
  await page.locator(selector).filter({hasText:text}).first().waitFor();
}
async function isPhone(page) {
  return page.evaluate(() => matchMedia('(max-width: 760px)').matches);
}
async function go(page, dest) {
  if (await isPhone(page)) {
    const barDest = {overview:'#tab-btn-viz', payments:'#tab-btn-banking', transactions:'#tab-btn-history'}[dest];
    if (barDest) { await page.locator(barDest).click(); return; }
    await page.locator('#btn-more').click();
    await page.locator('#menu-' + dest).click();
    return;
  }
  await page.locator('.side-link[data-dest="' + dest + '"]').click();
}
async function task(page, t) {
  if (await isPhone(page)) await page.locator('.bank-nav__btn[data-task="' + t + '"]').click();
  else await page.locator('.side-sublink[data-task="' + t + '"]').click();
}
async function openAccounts(page) {
  await go(page, 'accounts');
}
async function fillExpense(page, amount, description) {
  await page.evaluate(() => openReceipt({ currentTarget: document.activeElement || document.body }));
  assert.equal(await page.evaluate(() => document.activeElement.id), 'receipt-amount');
  await page.locator('#receipt-amount').fill(amount);
  await page.locator('#tx-form [name=description]').fill(description);
  await page.locator('#tx-form [name=category]').fill('Food');
  assert.equal(await page.locator('#tx-form-account').inputValue(), 'demo-wallet');
}
(async () => {
  try {
    fs.writeFileSync(path.join(temporary,'accounts.txt'),'STUDENT_EWALLET|demo-wallet|Demo student wallet|100.00|\n');
    fs.writeFileSync(path.join(temporary,'budgets.txt'),'BUDGET|demo-food|Food|50.00|80|' + month + '\n');
    fs.writeFileSync(path.join(temporary,'transactions.txt'),'');
    fs.writeFileSync(path.join(temporary,'payees.txt'),'');
    fs.writeFileSync(path.join(temporary,'loans.txt'),
      'LOAN|L001|demo-wallet|CAR|1482.56|3.20|12|1530.00|2026-01-01|ACTIVE\n' +
      'LOAN|L002|demo-wallet|STUDY|1000.00|1.00|12|1010.00||PENDING\n');
    await startServer();
    browser = await chromium.launch({headless:true, ...(process.env.FOP_BROWSER_PATH ? {executablePath:process.env.FOP_BROWSER_PATH} : {channel:'chrome'})});
    const page = await browser.newPage({viewport:{width:1440,height:1000}});
    page.on('pageerror', error => errors.push(error.message));
    await page.goto(url);
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 100.00');
    await go(page, 'overview');
    assert.equal(await page.locator('.side-link[data-dest="overview"]').getAttribute('aria-current'),'page');
    assert.equal(await page.locator('#btn-overview-connect').evaluate(b => getComputedStyle(b).textDecorationLine), 'none', 'section links are buttons');
    assert.equal(await page.locator('#btn-overview-connect').evaluate(b => getComputedStyle(b).borderTopWidth), '1px', 'section links are buttons');
    const bg = (sel) => page.locator(sel).evaluate(c => getComputedStyle(c).getPropertyValue('--card-bg').trim());
    const today = new Date().toLocaleDateString('sv-SE', {timeZone:'Asia/Kuala_Lumpur'});
    const [year, monthNumber, day] = today.split('-').map(Number);
    const remainingDays = new Date(Date.UTC(year, monthNumber, 0)).getUTCDate() - day + 1;
    const dailyAmount = (budget, cash) => 'RM ' + (Math.floor(Math.min(budget, cash) * 100 / remainingDays) / 100).toFixed(2) + ' / day';
    const hasCurrentBudget = today.slice(0, 7) === month;
    await checkText(page, '#safe-to-spend-per-day', dailyAmount(hasCurrentBudget ? 50 : 100, 100));
    await fillExpense(page,'12.50','Nasi lemak');
    assert.equal(await page.locator('#transaction-options').isVisible(),false);
    assert.equal(await page.locator('#tx-form [name=id]').getAttribute('type'),'hidden');
    await page.locator('#receipt-amount').focus();
    await page.locator('#receipt').screenshot({path:path.join(root,'build/expense-form-desktop.png')});
    await page.setViewportSize({width:1280,height:600});
    assert.equal(await page.evaluate(() => {
      const footer = document.querySelector('#tx-form>.form-actions').getBoundingClientRect();
      const body = document.querySelector('.receipt-body').getBoundingClientRect();
      return footer.bottom <= innerHeight && body.bottom <= footer.top + 1;
    }),true);
    await page.setViewportSize({width:1440,height:1000});
    let creations = 0;
    page.on('request', request => { if (request.url().endsWith('/api/transactions') && request.method() === 'POST') creations++; });
    await page.evaluate(() => { document.querySelector('#tx-form').requestSubmit(); document.querySelector('#tx-form').requestSubmit(); });
    await page.locator('#receipt').waitFor({state:'hidden'});
    await go(page, 'transactions');
    await checkText(page,'#transactions-tbody','Nasi lemak');
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 87.50');
    assert.equal(creations,1);
    await go(page, 'overview');
    await checkText(page, '#safe-to-spend-per-day', dailyAmount(hasCurrentBudget ? 37.5 : 87.5, 87.5));
    await checkText(page,'#gauges','RM 37.50 of RM 50.00 left');
    await checkText(page,'#gauges','on track');
    await checkText(page,'#stat-expense','RM 12.50');
    await go(page, 'transactions');
    const lunch = page.locator('#transactions-tbody tr').filter({hasText:'Nasi lemak'});
    await lunch.locator('summary').click();
    await lunch.getByText(/demo-wallet.*Food/).waitFor({state:'visible'});
    await lunch.locator('summary').click();
    await page.locator('#persistence-toggle').click();
    await page.locator('#btn-reload-data').click();
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#persistence-panel').isHidden(), true, 'Escape closes the status panel');
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 87.50');
    await go(page, 'overview');
    await page.screenshot({path:path.join(root,'build/campus-ledger-desktop.png'),fullPage:true});
    await fillExpense(page,'40.00','Budget check');
    await page.locator('#save-expense').click();
    await checkText(page,'#receipt-error','BudgetLimitExceededException · HTTP 422');
    assert.equal(await page.locator('#receipt-amount').inputValue(),'40.00');
    assert.equal(await page.locator('#tx-form [name=allowOverBudget]').isChecked(),false);
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await go(page, 'overview');
    await checkText(page,'#gauges','RM 2.50 over RM 50.00');
    await checkText(page,'#gauges','5% over');
    assert.equal(await page.locator('#gauges .pill--over').innerText(),'over');
    await fillExpense(page,'100.00','Balance check');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await checkText(page,'#receipt-error','InsufficientBalanceException');
    assert.equal(await page.locator('#tx-form-account').getAttribute('aria-invalid'),'true');
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(() => document.activeElement.id),'overview-page-title');
    await go(page, 'transactions');
    await page.locator('#ledger-filters>summary').click();
    await page.locator('#tx-filter-q').fill('hidden view');
    await page.locator('#tx-filter-form button').click();
    await checkText(page,'#transactions-tbody','No entries match');
    await go(page, 'overview');
    await fillExpense(page,'1.00','Hidden entry');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await page.locator('#save-feedback button').waitFor();
    await page.locator('#save-feedback button').click();
    await checkText(page,'#transactions-tbody','Hidden entry');
    // Assistant lives in a floating window opened from the bottom-right launcher.
    await page.locator('#btn-assistant').click();
    assert.equal(await page.locator('#btn-assistant').getAttribute('aria-expanded'),'true');
    assert.equal(await page.locator('#assistant-window').isVisible(),true);
    await page.locator('.chat-empty').waitFor({state:'visible'});
    await page.screenshot({path:path.join(root,'build/campus-assistant-welcome.png')});
    assert.equal(await page.locator('#chat-log .chat-msg.user').count(), 0);
    // Page-aware suggestions: "View transaction" landed on History, so the History presets show.
    assert.equal((await page.locator('#page-suggest-label').textContent()).includes('History'),true);
    assert.equal(await page.locator('#quick-chips .suggest-tile:visible').count(),3);
    // No ILMU_API_KEY: the backend fails fast (no offline fallback), so the Chat view shows the setup panel from boot.
    await checkText(page,'#ai-error-panel','ILMU_API_KEY');
    await checkText(page,'#ai-mode-badge','API key missing');
    const chatRequest = page.waitForRequest(request => request.url().endsWith('/api/ai/chat/stream') && request.method() === 'POST');
    await page.locator('#ai-chat-input').fill('How does PTPTN repayment work?');
    await page.locator('#ai-chat-send').click();
    await page.locator('.chat-empty').waitFor({state:'hidden'});
    assert.match((await chatRequest).postData(), /How does PTPTN repayment work/);
    assert.doesNotMatch((await chatRequest).postData(), /"page"/);
    await checkText(page,'#exception-banner','AIServiceException');
    await checkText(page,'#chat-log .chat-msg.assistant','could not answer');
    await checkText(page,'#ai-error-panel','.env');
    await checkText(page,'#ai-error-panel','config.txt');
    assert.equal(await page.locator('#ai-error-panel').isVisible(),true);
    await page.screenshot({path:path.join(root,'build/campus-assistant-key-missing.png')});
    // A live answer needs a real key, so stub one stream: it hides the panel and fills Sources.
    const sse = (type, data) => 'event: ' + type + '\ndata: ' + JSON.stringify(data) + '\n\n';
    const stubAnswer = 'PTPTN repayment starts after you graduate [1].';
    const stubMode = 'Pi Harness + ILMU-GLM-5.3 RAG (Live)';
    await page.route('**/api/ai/chat/stream', route => route.fulfill({status:200, contentType:'text/event-stream; charset=utf-8',
      body: sse('mode',{mode:stubMode}) + sse('text_delta',{delta:stubAnswer}) +
        sse('done',{mode:stubMode, answer:stubAnswer, citations:['epf_kwsp_ptptn_student.md|EPF and PTPTN for students|https://www.ptptn.gov.my'], toolActions:[]})}));
    await page.locator('#ai-chat-input').fill('How does PTPTN repayment work?');
    await page.locator('#ai-chat-send').click();
    await page.locator('#ai-error-panel').waitFor({state:'hidden'});
    await checkText(page,'#ai-mode-badge','Live');
    assert.equal((await page.locator('#ai-mode-badge').getAttribute('title')).includes('RAG'),false);
    await page.locator('#atab-sources').click();
    await checkText(page,'#knowledge-citations','PTPTN');
    await page.locator('#atab-chat').click();
    assert.equal(await page.locator('#btn-new-chat').isVisible(),true);
    for (const width of [1440, 1024, 820, 768, 390, 320]) {
      await page.setViewportSize({width, height:900});
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),true, 'Assistant fits at ' + width);
    }
    assert.equal(await page.locator('#btn-theme-toggle').count(),0,'dark mode toggle is gone');
    await page.reload();
    // The transcript and the open window survive a reload (sessionStorage).
    await page.locator('#assistant-window').waitFor({state:'visible'});
    await checkText(page,'#chat-log .chat-msg.user','How does PTPTN repayment work?');
    await page.locator('#chat-log .chat-msg.user.restored ~ .chat-msg.assistant.restored').first().waitFor();
    assert.equal(await page.locator('.chat-empty').isVisible(),false);
    assert.equal(await page.locator('#btn-assistant').getAttribute('aria-expanded'),'true');
    // New chat stores the previous conversation in campus-chats and brings the suggestions back.
    await page.setViewportSize({width:1440,height:1000});
    await page.locator('#btn-new-chat').click();
    await page.locator('.chat-empty').waitFor({state:'visible'});
    assert.equal(await page.locator('#chat-log .chat-msg').count(),0);
    assert.equal(await page.locator('#btn-new-chat').isVisible(),true);
    assert.notEqual(await page.evaluate(() => sessionStorage.getItem('campus-chats')),null);
    assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector('#quick-chips')).gridTemplateColumns.trim().split(/\s+/).length),1);
    assert.equal(await page.locator('#quick-chips .suggest-tile:visible').count(),3);
    await page.locator('#atab-sources').click();
    await checkText(page,'#knowledge-citations','Sources appear');
    await page.locator('#atab-chat').click();
    // Suggestions follow the page: Payments shows the Transfer preset.
    await go(page, 'payments');
    assert.equal((await page.locator('#page-suggest-label').textContent()).includes('Transfer'),true);
    // Escape closes the window and returns focus to the launcher.
    await page.locator('#ai-chat-input').focus();
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#assistant-window').isVisible(),false);
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-assistant');
    await page.locator('#btn-assistant').click();
    await page.locator('#assistant-window').waitFor({state:'visible'});
    await page.locator('#ai-chat-input').focus();
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-assistant');
    // On phones the header tabs become a bottom bar; the keyboard tests run there.
    await page.setViewportSize({width:390,height:844});
    // Arrow keys cycle the three bar tabs in order and wrap; Home and End jump to the ends.
    await page.locator('#tab-btn-viz').focus();
    for (const expected of ['banking','history','viz']) {
      await page.keyboard.press('ArrowRight');
      assert.equal(await page.evaluate(() => document.activeElement.id),'tab-btn-' + expected);
      assert.equal(await page.locator('#tab-btn-' + expected).getAttribute('aria-selected'),'true');
    }
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.evaluate(() => document.activeElement.id),'tab-btn-history');
    await page.keyboard.press('Home');
    assert.equal(await page.evaluate(() => document.activeElement.id),'tab-btn-viz');
    await page.keyboard.press('End');
    assert.equal(await page.evaluate(() => document.activeElement.id),'tab-btn-history');
    await page.keyboard.press('Home');
    assert.equal(await page.locator('#tab-viz').isVisible(),true);
    assert.equal(await page.locator('#tab-banking').isVisible(),false);
    // The first bar tab is labelled Overview; the old Ledger label is gone.
    assert.equal(await page.locator('#tab-btn-viz').innerText(),'Overview');
    // More menu: ArrowDown opens it, Escape returns focus to the button.
    await page.locator('#btn-more').focus();
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.locator('#more-menu').isVisible(),true);
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-accounts');
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-budgets');
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-insights');
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-loans');
    await page.keyboard.press('End');
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-demos');
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#more-menu').isVisible(),false);
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-more');
    // Choosing Loans leaves the Transfer bar tab NOT active and keeps More active.
    await page.keyboard.press('ArrowDown');
    await page.locator('#menu-loans').click();
    assert.equal(await page.locator('#tab-banking').isVisible(),true);
    assert.equal(await page.locator('#tab-btn-banking').evaluate(btn => btn.classList.contains('active')),false);
    assert.equal(await page.locator('#btn-more').evaluate(btn => btn.classList.contains('is-active')),true);
    await page.locator('#btn-more').click();
    await page.locator('#menu-budgets').click();
    assert.equal(await page.evaluate(() => document.body.dataset.dest),'budgets');
    assert.equal(await page.locator('.budget-admin-panel').isVisible(),true);
    assert.equal(await page.locator('#btn-more').evaluate(btn => btn.classList.contains('is-active')),true);
    await page.locator('#tab-btn-viz').click();
    await page.setViewportSize({width:1440,height:1000});
    // Dest memory on desktop: reload keeps the page; the sidebar marks exactly one link current.
    await go(page, 'payments');
    await page.reload();
    assert.equal(await page.locator('.side-link[data-dest="payments"]').getAttribute('aria-current'),'page');
    assert.equal(await page.locator('#tab-banking').isVisible(),true);
    assert.equal(await page.locator('.side-link[aria-current="page"]').count(),1);
    await go(page, 'accounts');
    await page.reload();
    assert.equal(await page.locator('#tab-accounts').isVisible(),true);
    assert.equal(await page.locator('.side-link[data-dest="accounts"]').getAttribute('aria-current'),'page');
    assert.equal(await page.locator('.side-link[aria-current="page"]').count(),1);
    await go(page, 'loans');
    await task(page, 'loanapply');
    await page.reload();
    assert.equal(await page.evaluate(() => document.getElementById('banking-task').value), 'loanapply', 'reload keeps Apply for a loan');
    assert.equal(await page.locator('.side-sublink[data-task="loanapply"]').getAttribute('aria-current'), 'true');
    await go(page, 'payments');
    await task(page, 'bills');
    await page.reload();
    assert.equal(await page.evaluate(() => document.getElementById('banking-task').value), 'bills', 'reload keeps Pay a bill');
    await go(page, 'loans');
    assert.equal(await page.evaluate(() => document.getElementById('banking-task').value), 'loans', 'switching page still opens its default sub-item');
    await go(page, 'officer');
    await page.reload();
    assert.equal(await page.locator('.side-link[data-dest="officer"]').getAttribute('aria-current'),'page');
    assert.equal(await page.evaluate(() => document.getElementById('banking-task').value),'officer');
    await page.evaluate(() => { sessionStorage.removeItem('campus-dest'); sessionStorage.setItem('campus-tab','history'); });
    await page.reload();
    assert.equal(await page.evaluate(() => document.body.dataset.dest),'transactions');
    assert.equal(await page.locator('#transactions-tbody .icon-action').count(), 0, 'History rows cannot be deleted');
    assert.equal(await page.locator('#tab-history th.col-act').count(), 0, 'No actions column on History');
    assert.equal(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight + 1), true, 'History page itself must not scroll');
    await page.setViewportSize({width:1366, height:768});
    assert.equal(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight + 1), true, 'History page must not scroll at 1366x768');
    assert.equal(await page.evaluate(() => { const w = [...document.querySelectorAll('#tab-history .table-wrap')].find(x => x.offsetParent); return !!w && getComputedStyle(w).overflowY === 'auto' && w.getBoundingClientRect().bottom <= innerHeight; }), true, 'History rows scroll inside the table, which fits the window');
    await page.setViewportSize({width:1280, height:700});
    assert.equal(await page.evaluate(() => document.documentElement.scrollHeight <= innerHeight + 1), true, 'History page must not scroll at 1280x700');
    await page.setViewportSize({width:1280, height:600});
    await page.locator('#ledger-filters').evaluate(d => { d.open = true; });
    assert.equal(await page.evaluate(() => [...document.querySelectorAll('#tab-history .table-wrap')].find(w => w.offsetParent).clientHeight >= 100), true, 'Short window still shows History rows');
    await page.locator('#ledger-filters').evaluate(d => { d.open = false; });
    await page.setViewportSize({width:1440, height:1000});
    await go(page, 'overview');
    // Sidebar keyboard: Tab from Overview reaches Budgets next; Enter navigates; only one link is current.
    await page.locator('.side-link[data-dest="overview"]').focus();
    await page.keyboard.press('Tab');
    assert.equal(await page.evaluate(() => document.activeElement.dataset.dest),'budgets');
    await page.locator('.side-link[data-dest="insights"]').focus();
    await page.keyboard.press('Tab');
    assert.equal(await page.evaluate(() => document.activeElement.dataset.dest),'transactions');
    await page.locator('.side-link[data-dest="budgets"]').focus();
    await page.keyboard.press('Enter');
    assert.equal(await page.evaluate(() => document.body.dataset.dest),'budgets');
    assert.equal(await page.locator('.budget-admin-panel').isVisible(),true);
    assert.equal(await page.locator('#providers-panel').isVisible(),false);
    assert.equal(await page.locator('.side-link[aria-current="page"]').count(),1);
    // Loans shows its two sub-items in the sidebar and no in-page task list.
    await go(page, 'loans');
    assert.deepEqual(await page.locator('.side-sublink[data-dest="loans"]:visible').evaluateAll(btns => btns.map(b => b.dataset.task)), ['loans','loanapply','loanpay']);
    assert.equal(await page.locator('.bank-nav').isVisible(), false);
    assert.equal(await page.locator('.side-sublink[data-dest="payments"]:visible').count(), 0, 'Payments sub-items stay collapsed off the Payments page');
    // Reload keeps the saved dest (sessionStorage campus-dest).
    await page.reload();
    assert.equal(await page.evaluate(() => document.body.dataset.dest),'loans');
    // Officer gets the full row (no 180px task column); the persistence status is a sidebar chip.
    await go(page, 'officer');
    assert.equal((await page.locator('.bank-panel[data-banking-task="officer"]').boundingBox()).width >= 600, true);
    assert.equal(await page.locator('#sidebar #persistence-bar').count(), 1, 'Persistence status lives in the sidebar');
    assert.equal(await page.locator('footer.persist').count(), 0, 'No footer bar');
    assert.match(await page.locator('#persistence-summary').textContent(), /Saved|Loaded|Not saved/);
    assert.deepEqual(await page.locator('#sidebar .side-link').evaluateAll(btns => btns.map(b => b.dataset.dest)),
      ['overview','budgets','insights','transactions','payments','loans','officer','demos','accounts']);
    await go(page, 'overview');
    await page.waitForFunction(() => ![...document.querySelectorAll('.side-sublink')].some(b => getComputedStyle(b).visibility === 'visible'), null, {timeout: 2000});
    assert.equal(await page.locator('.side-sublink:visible').count(), 0, 'No sub-items expanded on Overview');
    for (const width of [1440, 1024, 820, 768, 390, 320]) {
      await page.setViewportSize({width, height:900});
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth > innerWidth
        ? [...document.querySelectorAll('body *')].filter(node => !node.parentElement?.closest('.table-wrap')
            && node.getBoundingClientRect().right > innerWidth)
          .slice(0, 12).map(node => node.id || node.className || node.tagName)
        : []);
      assert.deepEqual(overflow, [], 'Ledger fits at ' + width);
      assert.equal(await page.evaluate(() => {
        const amount = document.querySelector('#stat-expense');
        const previous = amount.textContent;
        amount.textContent = 'RM 123,456,789.00';
        try {
          const summary = document.querySelector('.strip').getBoundingClientRect();
          return amount.scrollWidth <= amount.clientWidth && amount.getBoundingClientRect().right <= summary.right;
        } finally {
          amount.textContent = previous;
        }
      }), true, 'Long amount fits at ' + width);
    }
    // Banking controls only exist visually once that page is selected.
    await go(page, 'payments');
    assert.equal(await page.locator('#banking-task').getAttribute('tabindex'),'-1');
    for (const task of ['bills', 'payees', 'duitnow', 'loans', 'loanapply', 'loanpay', 'officer', 'cash']) {
      await page.locator('#banking-task').selectOption(task);
      assert.deepEqual(await page.locator('#tab-banking [data-banking-task]:visible').evaluateAll(panels =>
        panels.map(panel => panel.dataset.bankingTask)), [task]);
    }
    // The loan apply form moved off My loans onto its own Apply for a loan task.
    await page.locator('#banking-task').selectOption('loans');
    assert.equal(await page.locator('#tab-banking [data-banking-task="loans"] #loan-form').count(), 0, 'Apply form is not on My loans');
    assert.equal(await page.locator('#tab-banking [data-banking-task="loanapply"] #loan-form').count(), 1, 'Apply form lives on Apply for a loan');
    // One-off DuitNow transfer by account number, end to end (bank -> number -> amount -> ledger).
    await page.locator('#banking-task').selectOption('duitnow');
    await page.locator('[data-dn-type="ACCOUNT"]').click();
    await page.locator('.dn-bank[data-bank="CIMB Bank"]').waitFor({state:'visible'});
    await page.locator('#dn-bank-q').fill('cimb');
    await page.locator('#dn-bank-q').press('Enter');
    await page.locator('#dn-number').waitFor({state:'visible'});
    assert.equal(await page.locator('#dn-number-hint').textContent(), '10 digits');
    await page.locator('#dn-number').pressSequentially('8001234567');
    await page.locator('#dn-name').fill('Test Person');
    await page.locator('#dn-next').click();
    await page.locator('#duitnow-amount').waitFor({state:'visible'});
    const dnRecipient = await page.locator('#dn-recipient').textContent();
    assert.ok(dnRecipient.includes('Test Person'), 'recipient name shown: ' + dnRecipient);
    assert.ok(dnRecipient.includes('Account 8001234567 · CIMB Bank'), 'recipient detail shown: ' + dnRecipient);
    await page.locator('#duitnow-amount').pressSequentially('250');
    await page.locator('#duitnow-from input[name=accountId]').first().check();
    await page.locator('#duitnow-submit').click();
    await page.locator('[data-dn-step="type"]').waitFor({state:'visible'});
    const dnTransfers = await (await fetch(url + '/api/transactions?q=Test%20Person')).json();
    assert.equal(dnTransfers[0].extraField, 'Test Person · Account 8001234567 · CIMB Bank');
    assert.equal(Number(dnTransfers[0].amount).toFixed(2), '2.50');
    assert.equal((await fetch(url + '/api/transactions/' + encodeURIComponent(dnTransfers[0].id), {method:'DELETE'})).ok, true);
    // NRIC shows its full mask as a ghost before any digit is typed.
    await page.locator('[data-dn-type="NRIC"]').click();
    await page.locator('#dn-number').waitFor({state:'visible'});
    assert.equal(await page.locator('#dn-number-ghost').textContent(), 'xxxxxx-xx-xxxx');
    await page.locator('[data-dn-step="recipient"] .dn-back').click();
    await page.locator('[data-dn-step="type"]').waitFor({state:'visible'});
    await go(page, 'overview');
    await page.setViewportSize({width:390,height:844});
    await page.emulateMedia({reducedMotion:'reduce'});
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),true);
    await fillExpense(page,'1.00','Mobile lunch');
    assert.equal(await page.evaluate(() => document.querySelector('#receipt').scrollWidth <= innerWidth),true);
    await page.screenshot({path:path.join(root,'build/campus-ledger-mobile-receipt.png'),fullPage:true});
    await page.locator('#receipt').screenshot({path:path.join(root,'build/expense-form-mobile.png')});
    assert.equal(await page.evaluate(() => document.querySelector('#save-expense').getBoundingClientRect().bottom <= innerHeight),true);
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 45.50');
    await page.screenshot({path:path.join(root,'build/campus-ledger-mobile.png'),fullPage:true});
    // Phone shell: the header tabs become a bottom bar with an Assistant item; the assistant opens as a sheet
    // above that bar, a bar tab brings the page back, and a transaction ID in an answer opens it in History.
    assert.equal(await page.locator('.appbar__navwrap').evaluate(n => getComputedStyle(n).position),'fixed');
    assert.equal(await page.locator('#btn-assistant').isVisible(),false);
    await page.locator('#nav-assistant').click();
    assert.equal(await page.locator('#nav-assistant').getAttribute('aria-expanded'),'true');
    assert.equal(await page.evaluate(() => document.querySelector('#assistant-window').getBoundingClientRect().bottom
      <= document.querySelector('.appbar__navwrap').getBoundingClientRect().top + 1),true,'Assistant sheet sits above the bar');
    await go(page, 'overview');
    assert.equal(await page.locator('#assistant-window').isVisible(),false);
    assert.equal(await page.locator('#tab-viz').isVisible(),true);
    const phoneTxId = await page.evaluate(async () => (await (await fetch('/api/transactions')).json())[0].id);
    const phoneAnswer = 'Your latest entry is ' + phoneTxId + '.';
    await page.route('**/api/ai/chat/stream', route => route.fulfill({status:200, contentType:'text/event-stream; charset=utf-8',
      body: sse('text_delta',{delta:phoneAnswer}) + sse('done',{answer:phoneAnswer, citations:[], toolActions:[]})}));
    await page.locator('#nav-assistant').click();
    await page.locator('#ai-chat-input').fill('What did I spend most on?');
    await page.locator('#ai-chat-send').click();
    await page.locator('#chat-log .tx-ref[data-tx-id="' + phoneTxId + '"]').last().click();
    await page.locator('#transactions-tbody [data-transaction-id="' + phoneTxId + '"]').waitFor();
    assert.equal(await page.locator('#assistant-window').isVisible(),false);
    assert.equal(await page.locator('#tx-filter-q').inputValue(),phoneTxId);
    await page.unroute('**/api/ai/chat/stream');
    await go(page, 'overview');
    // A failed analytics response clears stale charts and exposes a working retry.
    await page.route('**/api/analytics/summary?*', route => route.fulfill({status:503,contentType:'application/json',body:'{"error":"Unavailable","message":"Test unavailable"}'}));
    await go(page, 'overview');
    await page.evaluate(() => refreshAnalytics());
    await checkText(page,'#spending-error','Spending unavailable');
    await page.unroute('**/api/analytics/summary?*');
    await page.locator('#retry-spending').click();
    await page.locator('#spending-error').waitFor({state:'hidden'});
    // Keep account, budget, income and transfer operations reachable through their sections.
    await go(page, 'accounts');
    await page.locator('#btn-add-account').click();
    await page.locator('#account-form [name=id]').fill('second');
    await page.locator('#account-form [name=type]').selectOption('STUDENT_EWALLET');
    await page.locator('#account-form [name=name]').fill('Second wallet');
    await page.locator('#account-form [name=balance]').fill('0.00');
    await page.locator('#account-form button[type=submit]').click();
    await checkText(page,'#accounts-tbody','Second wallet');
    await go(page, 'transactions');
    await page.locator('#btn-statement').click();
    assert.equal(await page.locator('#statement-dialog').isVisible(), true);
    await page.locator('#statement-close').click();
    await page.locator('#statement-dialog').waitFor({state:'hidden'});
    await go(page, 'budgets');
    await page.locator('#budgets-tbody').getByRole('button',{name:'Edit',exact:true}).click();
    await page.locator('#budget-form [name=monthlyLimit]').fill('60.00');
    await page.locator('#budget-form button[type=submit]').click();
    await go(page, 'overview');
    await checkText(page,'#gauges','RM 60.00');
    await go(page, 'budgets');
    await page.locator('#btn-add-budget').click();
    await page.locator('#budget-form [name=id]').fill('transport');
    await page.locator('#budget-form [name=category]').fill('Transport');
    await page.locator('#budget-form [name=monthlyLimit]').fill('20.00');
    await page.locator('#budget-form [name=alertThresholdPct]').fill('80');
    await page.locator('#budget-form [name=month]').fill(month);
    await page.locator('#budget-form button[type=submit]').click();
    await checkText(page,'#budgets-tbody','Transport');
    page.on('dialog', dialog => dialog.accept());
    await page.locator('#budgets-tbody tr').filter({hasText:'Transport'}).getByRole('button',{name:'Delete',exact:true}).click();
    await page.locator('#budgets-tbody tr').filter({hasText:'Transport'}).waitFor({state:'hidden'});
    await go(page, 'accounts');
    await page.locator('#accounts-tbody tr').filter({hasText:'Second wallet'}).getByRole('button',{name:'Delete',exact:true}).click();
    await page.locator('#accounts-tbody tr').filter({hasText:'Second wallet'}).waitFor({state:'hidden'});
    await checkText(page,'#accounts-tbody','RM 45.50');
    await stopServer();
    await startServer();
    const accounts = await (await fetch(url + '/api/accounts')).json();
    assert.equal(accounts[0].balance,'45.50');
    const summary = await (await fetch(url + '/api/analytics/summary?month=' + month)).json();
    assert.equal(summary.budgetBurnRates[0].spent,'54.50');
    await page.reload();
    await go(page, 'overview');
    await page.locator('#btn-view-bills').click();
    await page.locator('#bills-dialog').waitFor({state:'visible'});
    await checkText(page, '#bills-unpaid-total', 'RM 0.00');
    await page.locator('#btn-schedule-bill').click();
    await page.locator('#bill-name').fill('Rent');
    await page.locator('#bill-amount').fill('15.00');
    await page.locator('#bill-due-date').fill(today);
    await page.locator('#bill-recurrence').selectOption('MONTHLY');
    await page.locator('#bills-form-submit').click();
    await checkText(page, '#bills-unpaid-total', 'RM 15.00');
    await checkText(page, '#bills-occurrences', 'Monthly');
    assert.equal(await page.evaluate(() => document.querySelector('#bills-dialog').scrollWidth <= innerWidth),true);
    await page.keyboard.press('Escape');
    await page.locator('#bills-dialog').waitFor({state:'hidden'});
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-view-bills');
    await page.locator('#btn-view-bills').click();
    await page.locator('#bills-occurrences').getByRole('button',{name:/Pay/}).first().click();
    assert.equal(await page.locator('#bill-payment-amount').inputValue(),'0.00');
    await page.locator('#bill-payment-amount').pressSequentially('1500');
    assert.equal(await page.locator('#bill-payment-amount').inputValue(),'15.00');
    await checkText(page, '#bill-scheduled-context', 'Rent');
    await page.locator('#bill-form [name=accountId]').selectOption('demo-wallet');
    assert.equal(await page.locator('#utility-bill-fields').isVisible(), false);
    await page.locator('#bill-form button[type=submit]').click();
    await page.locator('#bill-scheduled-context').waitFor({state:'hidden'});
    assert.equal(await page.locator('#utility-bill-fields').isVisible(), true);
    const rentPayments = await (await fetch(url + '/api/transactions?q=Rent')).json();
    assert.equal(rentPayments[0].description, 'Rent');
    await go(page, 'overview');
    await page.locator('#btn-view-bills').click();
    await checkText(page, '#bills-unpaid-total', 'RM 0.00');
    // Pay instalment options: monthly / full settlement fill and lock the amount, other frees it.
    // Last block on purpose: the wallet is topped up so the RM 127.50 instalment can actually be paid.
    await page.keyboard.press('Escape');
    await page.locator('#bills-dialog').waitFor({state:'hidden'});
    assert.equal((await fetch(url + '/api/accounts/demo-wallet/deposit', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({amount:'200.00'})})).ok, true);
    await go(page, 'loans');
    await task(page, 'loanpay');
    const payRadio = page.locator('#loan-pay-cards input[value="L001"]');
    await payRadio.waitFor({state:'attached'});
    assert.equal(await payRadio.isChecked(), true, 'single active loan is auto-checked');
    await checkText(page, '#loan-pay-opt-monthly', 'RM 127.50');
    await checkText(page, '#loan-pay-summary', 'RM 127.50');
    assert.equal((await page.locator('#loan-pay-submit').textContent()).trim(), 'Pay RM 127.50');
    assert.equal(await page.locator('#loan-pay-amount-field').evaluate(f => f.hidden), true);
    await page.locator('label.pay-opt', {has: page.locator('input[value="other"]')}).click();
    assert.equal(await page.locator('#loan-pay-amount-field').evaluate(f => f.hidden), false);
    await page.locator('label.pay-opt', {has: page.locator('input[value="monthly"]')}).click();
    assert.equal(await page.locator('#loan-pay-amount-field').evaluate(f => f.hidden), true);
    const payNumber = text => Number(text.replace(/[^0-9.]/g, ''));
    const fullBefore = (await page.locator('#loan-pay-opt-full').textContent()).trim();
    const payAmount = page.locator('#loan-pay-amount');
    assert.equal(await payAmount.inputValue(), '127.50');
    assert.equal(await payAmount.evaluate(e => e.readOnly), true);
    await page.locator('label.pay-opt', {has: page.locator('input[value="full"]')}).click();
    assert.equal(payNumber(await payAmount.inputValue()), payNumber(fullBefore), 'full settlement fills the outstanding');
    assert.equal(await payAmount.evaluate(e => e.readOnly), true);
    await page.locator('label.pay-opt', {has: page.locator('input[value="other"]')}).click();
    assert.equal(await payAmount.inputValue(), '0.00');
    assert.equal(await payAmount.evaluate(e => e.readOnly), false);
    await page.locator('label.pay-opt', {has: page.locator('input[value="monthly"]')}).click();
    await page.locator('#loan-pay-submit').click();
    await page.waitForFunction(before => document.querySelector('#loan-pay-opt-full').textContent.trim() !== before, fullBefore);
    const fullAfter = (await page.locator('#loan-pay-opt-full').textContent()).trim();
    assert.equal(Math.round((payNumber(fullBefore) - payNumber(fullAfter)) * 100), 12750, 'full settlement dropped by one instalment');
    assert.equal(await page.locator('#loan-pay-opts input[name="payOpt"]:checked').getAttribute('value'), 'monthly');
    assert.equal(await payAmount.inputValue(), '127.50');
    await go(page, 'payments');
    await task(page, 'bills');
    await page.locator('#saved-bills-empty').waitFor({state:'visible'});
    assert.equal(await page.locator('#saved-bills input[name="savedBill"]').count(), 0);
    await page.locator('#btn-add-bill').click();
    await page.locator('#add-bill').waitFor({state:'visible'});
    assert.equal(await page.locator('#bill-form').isVisible(), false);
    await checkText(page, '#biller-picker', 'Electricity & water');
    await checkText(page, '#biller-picker', 'Mobile & internet');
    await checkText(page, '#biller-picker', 'TV');
    assert.equal(await page.locator('#biller-picker input[value="TNB"]').isChecked(), true);
    await checkText(page, '#saved-bill-account-label', 'Account number');
    await page.locator('#saved-bill-account').fill('2200 1234 5678');
    await page.locator('#saved-bill-account').dispatchEvent('input');
    assert.equal(await page.locator('#saved-bill-account').inputValue(), '220012345678');
    await page.locator('#saved-bill-account').fill('22001234567');
    await page.locator('#saved-bill-account').dispatchEvent('input');
    await page.locator('#saved-bill-form [name=nickname]').fill('Home');
    await page.locator('#saved-bill-form button[type=submit]').click();
    await checkText(page, '#exception-banner', '12 digits');
    assert.equal(await page.locator('#add-bill').isVisible(), true);
    assert.equal(await page.locator('#saved-bill-form [name=nickname]').inputValue(), 'Home');
    await page.locator('#exception-banner-close').click();
    await page.locator('#saved-bill-account').fill('220012345678');
    await page.locator('#saved-bill-account').dispatchEvent('input');
    await page.locator('#saved-bill-form button[type=submit]').click();
    await page.locator('#add-bill').waitFor({state:'hidden'});
    await checkText(page, '#saved-bills', 'Home');
    await checkText(page, '#saved-bills', 'TNB · 220012345678');
    assert.equal(await page.locator('#saved-bills input[name="savedBill"]').first().isChecked(), true);
    await page.locator('#btn-add-bill').click();
    await page.locator('#biller-picker label', {has: page.locator('input[value="MAXIS"]')}).click();
    await checkText(page, '#saved-bill-account-label', 'Mobile number');
    await page.locator('#saved-bill-account').fill('012-345 6789');
    await page.locator('#saved-bill-account').dispatchEvent('input');
    await page.locator('#saved-bill-form button[type=submit]').click();
    await page.locator('#add-bill').waitFor({state:'hidden'});
    await checkText(page, '#saved-bills', 'Maxis · 0123456789');
    assert.equal(await page.locator('#saved-bills input[name="savedBill"]:checked').evaluate(e => e.closest('.saved-bill-row').textContent.includes('Maxis')), true);
    await page.locator('#saved-bills .saved-bill-row', {hasText:'TNB'}).locator('label.payee-row__pick').click();
    assert.equal(await page.locator('#saved-bills .saved-bill-row', {hasText:'TNB'}).locator('input').isChecked(), true);
    await page.locator('#bill-form [name=accountId]').selectOption('demo-wallet');
    const amt = page.locator('#bill-payment-amount');
    await amt.click();
    await amt.press('Control+A');
    await amt.press('Backspace');
    await amt.pressSequentially('100');
    assert.equal(await amt.inputValue(), '1.00');
    await page.locator('#bill-form button[type=submit]').click();
    let txHasTnb = false;
    for (let i = 0; i < 25 && !txHasTnb; i++) {
      await page.waitForTimeout(200);
      const txText = await page.evaluate(async u => (await (await fetch(u)).text()), url + '/api/transactions');
      txHasTnb = txText.includes('TNB · 220012345678');
    }
    assert.equal(txHasTnb, true);
    await page.reload();
    await go(page, 'payments');
    await task(page, 'bills');
    await checkText(page, '#saved-bills', 'Home');
    while (await page.locator('#saved-bills [data-delete-saved-bill]').count() > 0) {
      const beforeDelete = await page.locator('#saved-bills [data-delete-saved-bill]').count();
      await page.locator('#saved-bills [data-delete-saved-bill]').first().click();
      await page.waitForFunction(n => document.querySelectorAll('#saved-bills [data-delete-saved-bill]').length < n, beforeDelete);
    }
    await page.locator('#saved-bills-empty').waitFor({state:'visible'});
    // Installable app: manifest and icons are served with the right types, and the service worker
    // (static shell only) is active on 127.0.0.1.
    const manifestResponse = await fetch(url + '/manifest.webmanifest');
    assert.match(manifestResponse.headers.get('content-type'), /^application\/manifest\+json/);
    const manifest = await manifestResponse.json();
    assert.equal(manifest.display,'standalone');
    assert.equal(manifest.start_url,'/');
    for (const icon of manifest.icons) {
      const iconResponse = await fetch(url + '/' + icon.src);
      assert.equal(iconResponse.status,200);
      assert.equal(iconResponse.headers.get('content-type'), icon.type);
    }
    assert.equal(await page.locator('link[rel=manifest]').getAttribute('href'),'manifest.webmanifest');
    assert.match(await page.evaluate(async () => (await navigator.serviceWorker.ready).active.scriptURL), /\/sw\.js$/);
    assert.equal(await page.evaluate(async () => (await caches.keys()).length > 0 && (await (await caches.open((await caches.keys())[0])).keys()).every(r => !new URL(r.url).pathname.startsWith('/api/'))), true);
    assert.equal((await fetch(url + '/api/providers/RYT/link', {method:'POST', headers:{'Content-Type':'application/json'}, body:'{}'})).ok, true);
    await page.reload(); await go(page, 'overview');
    await page.locator('#accounts-grid .bank-card[data-id="RYT-SAV"]').waitFor();
    assert.equal((await bg('#accounts-grid .bank-card[data-id="RYT-SAV"]')).toLowerCase(), '#23246b', 'linked Ryt card takes the Ryt colour');
    assert.equal((await bg('#accounts-grid .bank-card[data-id="demo-wallet"]')).toLowerCase(), '#5a2630', 'unlinked e-wallet card keeps its type colour');
    assert.deepEqual(errors,[]);
    console.log('PASS: desktop/mobile ledger, AI error handling, restart, scheduled bills, linked payments, pay instalment options and saved bills.');
  } finally {
    if (browser) await browser.close();
    await stopServer();
    fs.rmSync(temporary,{recursive:true,force:true});
  }
})().catch(error => { console.error(error); process.exitCode=1; });
