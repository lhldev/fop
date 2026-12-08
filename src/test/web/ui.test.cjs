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
async function openAccounts(page) {
  await page.locator('#btn-more').click();
  await page.locator('#menu-accounts').click();
}
async function fillExpense(page, amount, description) {
  if ((await page.locator('#tab-btn-viz').evaluate(btn => btn.getAttribute('aria-selected'))) !== 'true') await page.locator('#tab-btn-viz').click();
  await page.locator('#btn-add-expense').click();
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
    await startServer();
    browser = await chromium.launch({headless:true, ...(process.env.FOP_BROWSER_PATH ? {executablePath:process.env.FOP_BROWSER_PATH} : {channel:'chrome'})});
    const page = await browser.newPage({viewport:{width:1440,height:1000}});
    page.on('pageerror', error => errors.push(error.message));
    await page.goto(url);
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 100.00');
    await page.locator('#tab-btn-viz').click();
    assert.equal(await page.locator('#tab-btn-viz').getAttribute('aria-selected'),'true');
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
    await page.locator('#tab-btn-history').click();
    await checkText(page,'#transactions-tbody','Nasi lemak');
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 87.50');
    assert.equal(creations,1);
    await page.locator('#tab-btn-viz').click();
    await checkText(page, '#safe-to-spend-per-day', dailyAmount(hasCurrentBudget ? 37.5 : 87.5, 87.5));
    await checkText(page,'#gauges','RM 12.50 of RM 50.00');
    await checkText(page,'#gauges','on track');
    await checkText(page,'#stat-expense','RM 12.50');
    await page.locator('#tab-btn-history').click();
    const lunch = page.locator('#transactions-tbody tr').filter({hasText:'Nasi lemak'});
    await lunch.locator('summary').click();
    await lunch.getByText(/demo-wallet.*Food/).waitFor({state:'visible'});
    await lunch.locator('summary').click();
    await page.locator('#btn-reload-data').click();
    await openAccounts(page);
    await checkText(page,'#accounts-tbody','RM 87.50');
    await page.locator('#tab-btn-viz').click();
    await page.screenshot({path:path.join(root,'build/campus-ledger-desktop.png'),fullPage:true});
    await fillExpense(page,'40.00','Budget check');
    await page.locator('#save-expense').click();
    await checkText(page,'#receipt-error','BudgetLimitExceededException · HTTP 422');
    assert.equal(await page.locator('#receipt-amount').inputValue(),'40.00');
    assert.equal(await page.locator('#tx-form [name=allowOverBudget]').isChecked(),false);
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await page.locator('#tab-btn-viz').click();
    await checkText(page,'#gauges','RM 52.50 of RM 50.00');
    await checkText(page,'#gauges','5% over');
    assert.equal(await page.locator('#gauges .pill--over').innerText(),'over');
    await fillExpense(page,'100.00','Balance check');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await checkText(page,'#receipt-error','InsufficientBalanceException');
    assert.equal(await page.locator('#tx-form-account').getAttribute('aria-invalid'),'true');
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-add-expense');
    await page.locator('#tab-btn-history').click();
    await page.locator('#ledger-filters>summary').click();
    await page.locator('#tx-filter-q').fill('hidden view');
    await page.locator('#tx-filter-form button').click();
    await checkText(page,'#transactions-tbody','No entries match');
    await page.locator('#tab-btn-viz').click();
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
    // Suggestions follow the page: Banking shows the Transfer preset.
    await page.locator('#tab-btn-banking').click();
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
    // Arrow keys cycle the three header tabs in order and wrap; Home and End jump to the ends.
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
    // The first tab is labelled Overview; the old Ledger label is gone.
    assert.equal(await page.locator('#tab-btn-viz').innerText(),'Overview');
    // More menu: ArrowDown opens it, Escape returns focus to the button.
    await page.locator('#btn-more').focus();
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.locator('#more-menu').isVisible(),true);
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-accounts');
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-insights');
    await page.keyboard.press('ArrowDown');
    assert.equal(await page.evaluate(() => document.activeElement.id),'menu-demos');
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#more-menu').isVisible(),false);
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-more');
    // Choosing Demos shows its page and marks the more button active.
    await page.keyboard.press('ArrowDown');
    await page.locator('#menu-demos').click();
    assert.equal(await page.locator('#tab-demos').isVisible(),true);
    assert.equal(await page.locator('#btn-more').evaluate(btn => btn.classList.contains('is-active')),true);
    await page.locator('#tab-btn-viz').click();
    // Tab memory includes Banking and the menu pages.
    await page.locator('#tab-btn-banking').click();
    await page.reload();
    assert.equal(await page.locator('#tab-btn-banking').getAttribute('aria-selected'),'true');
    assert.equal(await page.locator('#tab-banking').isVisible(),true);
    await page.locator('#btn-more').click();
    await page.locator('#menu-accounts').click();
    await page.reload();
    assert.equal(await page.locator('#tab-accounts').isVisible(),true);
    assert.equal(await page.locator('#btn-more').evaluate(btn => btn.classList.contains('is-active')),true);
    await page.locator('#tab-btn-viz').click();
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
          const summary = document.querySelector('.flow-panel').getBoundingClientRect();
          const button = document.querySelector('#btn-add-expense').getBoundingClientRect();
          return amount.scrollWidth <= amount.clientWidth && button.right <= summary.right
            && button.bottom <= summary.bottom;
        } finally {
          amount.textContent = previous;
        }
      }), true, 'Long amount and expense action fit at ' + width);
    }
    // Banking now has its own tab; its controls only exist visually once that tab is selected.
    await page.locator('#tab-btn-banking').click();
    assert.equal(await page.locator('#banking-task').getAttribute('tabindex'),'-1');
    for (const task of ['bills', 'payees', 'duitnow', 'loans', 'officer', 'statement', 'cash']) {
      await page.locator('#banking-task').selectOption(task);
      assert.deepEqual(await page.locator('#tab-banking [data-banking-task]:visible').evaluateAll(panels =>
        panels.map(panel => panel.dataset.bankingTask)), [task]);
    }
    await page.locator('#tab-btn-viz').click();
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
    await page.locator('#tab-btn-viz').click();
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
    await page.locator('#tab-btn-viz').click();
    // A failed analytics response clears stale charts and exposes a working retry.
    await page.route('**/api/analytics/summary?*', route => route.fulfill({status:503,contentType:'application/json',body:'{"error":"Unavailable","message":"Test unavailable"}'}));
    await page.locator('#tab-btn-viz').click();
    await page.evaluate(() => refreshAnalytics());
    await checkText(page,'#spending-error','Spending unavailable');
    await page.unroute('**/api/analytics/summary?*');
    await page.locator('#retry-spending').click();
    await page.locator('#spending-error').waitFor({state:'hidden'});
    // Keep account, budget, income and transfer operations reachable through their sections.
    await page.locator('#btn-more').click();
    await page.locator('#menu-accounts').click();
    await page.locator('#btn-add-account').click();
    await page.locator('#account-form [name=id]').fill('second');
    await page.locator('#account-form [name=type]').selectOption('STUDENT_EWALLET');
    await page.locator('#account-form [name=name]').fill('Second wallet');
    await page.locator('#account-form [name=balance]').fill('0.00');
    await page.locator('#account-form button[type=submit]').click();
    await checkText(page,'#accounts-tbody','Second wallet');
    await page.locator('#tab-btn-history').click();
    await page.locator('#btn-add-tx').click();
    assert.equal(await page.locator('#transaction-options').isVisible(),true);
    await page.locator('#receipt-amount').fill('2.00');
    await page.locator('#tx-form [name=description]').fill('Transfer check');
    await page.locator('#tx-form [name=category]').fill('Transfer');
    await page.locator('#tx-form-account').selectOption('demo-wallet');
    await page.locator('#tx-form-type').selectOption('TRANSFER');
    await page.locator('#tx-form-secondary').selectOption('second');
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await page.locator('#btn-more').click();
    await page.locator('#menu-accounts').click();
    await checkText(page,'#accounts-tbody','RM 43.50');
    const transfer = (await (await fetch(url + '/api/transactions?q=Transfer%20check')).json())[0];
    assert.equal(transfer.targetAccountId,'second');
    await fetch(url + '/api/transactions/' + transfer.id, {method:'DELETE'});
    await page.locator('#tab-btn-history').click();
    await page.locator('#btn-add-tx').click();
    await page.locator('#receipt-amount').fill('5.00');
    await page.locator('#tx-form [name=description]').fill('Income check');
    await page.locator('#tx-form [name=category]').fill('Allowance');
    await page.locator('#tx-form-account').selectOption('demo-wallet');
    await page.locator('#tx-form-type').selectOption('INCOME');
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await page.locator('#btn-more').click();
    await page.locator('#menu-accounts').click();
    await checkText(page,'#accounts-tbody','RM 50.50');
    const income = (await (await fetch(url + '/api/transactions?q=Income%20check')).json())[0];
    await fetch(url + '/api/transactions/' + income.id, {method:'DELETE'});
    await page.locator('#budgets-tbody').getByRole('button',{name:'Edit',exact:true}).click();
    await page.locator('#budget-form [name=monthlyLimit]').fill('60.00');
    await page.locator('#budget-form button[type=submit]').click();
    await page.locator('#tab-btn-viz').click();
    await checkText(page,'#gauges','RM 60.00');
    await page.locator('#btn-more').click();
    await page.locator('#menu-accounts').click();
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
    await page.locator('#tab-btn-viz').click();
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
    assert.equal(await page.locator('#bill-payment-amount').inputValue(),'15.00');
    await checkText(page, '#bill-scheduled-context', 'Rent');
    await page.locator('#bill-form [name=accountId]').selectOption('demo-wallet');
    assert.equal(await page.locator('#utility-bill-fields').isVisible(), false);
    await page.locator('#bill-form button[type=submit]').click();
    await page.locator('#bill-scheduled-context').waitFor({state:'hidden'});
    assert.equal(await page.locator('#utility-bill-fields').isVisible(), true);
    const rentPayments = await (await fetch(url + '/api/transactions?q=Rent')).json();
    assert.equal(rentPayments[0].description, 'Rent');
    await page.locator('#tab-btn-viz').click();
    await page.locator('#btn-view-bills').click();
    await checkText(page, '#bills-unpaid-total', 'RM 0.00');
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
    assert.deepEqual(errors,[]);
    console.log('PASS: desktop/mobile ledger, AI error handling, restart, scheduled bills and linked payments.');
  } finally {
    if (browser) await browser.close();
    await stopServer();
    fs.rmSync(temporary,{recursive:true,force:true});
  }
})().catch(error => { console.error(error); process.exitCode=1; });
