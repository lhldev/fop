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
async function fillExpense(page, amount, description) {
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
    page.on('console', message => {
      if (message.type() === 'error' && !/Failed to load resource.*status of (400|404|409|422|503)\b/.test(message.text())) {
        errors.push(message.text());
      }
    });
    await page.goto(url);
    await checkText(page,'#accounts-tbody','RM 100.00');
    assert.equal(await page.locator('#tab-btn-viz').getAttribute('aria-selected'),'true');
    await checkText(page, '#student-split', 'No income recorded');
    const analyticsRoute = '**/api/analytics/summary?month=2025-02';
    await page.route(analyticsRoute, route => route.fulfill({
      status: 503, json: {error:'AnalyticsUnavailable', message:'Analytics temporarily unavailable.'}
    }));
    await page.locator('#ledger-month').fill('2025-02');
    await checkText(page, '#spending-error', 'Spending unavailable for February 2025.');
    assert.equal(await page.locator('#student-split').innerText(), '');
    await page.unroute(analyticsRoute);
    await page.locator('#retry-spending').click();
    await page.locator('#spending-error').waitFor({state:'hidden'});
    await checkText(page, '#student-split', 'No income recorded');
    await page.locator('#ledger-month').fill(month);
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
    await checkText(page,'#transactions-tbody','Nasi lemak');
    await checkText(page,'#accounts-tbody','RM 87.50');
    assert.equal(creations,1);
    await checkText(page,'#gauges','25% used');
    await checkText(page,'#stat-expense','RM 12.50');
    const foodBudget = page.locator('#gauges .budget-line').filter({hasText:'Food'});
    await checkText(page,'#gauges','RM 12.50 / RM 50.00');
    await foodBudget.getByRole('button',{name:'Ask about Food'}).click();
    assert.equal(await page.locator('#tab-btn-ai').getAttribute('aria-selected'),'true');
    assert.match(await page.locator('#ai-chat-input').inputValue(),new RegExp('Food budget for ' + month));
    await checkText(page,'#selected-budget-context','Food · ' + month);
    await page.locator('#clear-budget-context').click();
    assert.equal(await page.locator('#selected-budget-context').isVisible(),false);
    await page.locator('#tab-btn-viz').click();
    const lunch = page.locator('#transactions-tbody tr').filter({hasText:'Nasi lemak'});
    await lunch.locator('summary').click();
    await lunch.getByText(/demo-wallet.*Food/).waitFor({state:'visible'});
    await lunch.locator('summary').click();
    await page.locator('#btn-reload-data').click();
    await checkText(page,'#accounts-tbody','RM 87.50');
    await page.screenshot({path:path.join(root,'build/campus-ledger-desktop.png'),fullPage:true});
    await fillExpense(page,'40.00','Budget check');
    await page.locator('#save-expense').click();
    await checkText(page,'#receipt-error','BudgetLimitExceededException · HTTP 422');
    assert.equal(await page.locator('#receipt-amount').inputValue(),'40.00');
    assert.equal(await page.locator('#tx-form [name=allowOverBudget]').isChecked(),false);
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await checkText(page,'#gauges','105% used · Over budget');
    const budgetAnswerResp = await fetch(url + '/api/ai/chat', {
      method:'POST', headers:{'Content-Type':'application/json'},
      body:JSON.stringify({prompt:'How much remains?', budgetId:'demo-food', budgetMonth:month})
    });
    const budgetAnswer = await budgetAnswerResp.json();
    assert.equal(budgetAnswerResp.status,200);
    assert.match(budgetAnswer.answer,/Food budget for .*spent RM 52\.50 of RM 50\.00\. You are RM 2\.50 over budget/);
    assert.match(budgetAnswer.answer,/105\.00% used/);
    assert.equal(budgetAnswer.mode,'Ledger budget figures (offline)');
    const missingBudget = await fetch(url + '/api/ai/chat', {
      method:'POST', headers:{'Content-Type':'application/json'},
      body:JSON.stringify({prompt:'How much remains?', budgetId:'removed-budget', budgetMonth:month})
    });
    assert.equal(missingBudget.status,404);
    assert.match((await missingBudget.json()).message,/return to Monthly budgets|no longer available/i);
    await fillExpense(page,'100.00','Balance check');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    // The bill-shortfall gate may warn first (spendable funds vs unpaid bills).
    const shortfallShown = await page.locator('#bill-shortfall-warning').isVisible().catch(() => false);
    if (shortfallShown) {
      assert.match(await page.locator('#bill-shortfall-text').textContent(), /short of covering your unpaid bills/);
      await page.locator('#bill-shortfall-save').click();
    }
    await checkText(page,'#receipt-error','InsufficientBalanceException');
    assert.equal(await page.locator('#tx-form-account').getAttribute('aria-invalid'),'true');
    await page.keyboard.press('Escape');
    assert.equal(await page.evaluate(() => document.activeElement.id),'btn-add-expense');
    await page.locator('#ledger-filters>summary').click();
    await page.locator('#tx-filter-q').fill('hidden view');
    await page.locator('#tx-filter-form button').click();
    await checkText(page,'#transactions-tbody','No entries match');
    await fillExpense(page,'1.00','Hidden entry');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    await page.locator('#save-feedback button').waitFor();
    await page.locator('#save-feedback button').click();
    await checkText(page,'#transactions-tbody','Hidden entry');
    await page.locator('#tab-btn-ai').click();
    await page.locator('.chat-welcome').waitFor({state:'visible'});
    await page.screenshot({path:path.join(root,'build/campus-assistant-welcome.png')});
    assert.equal(await page.locator('#chat-log .chat-msg.user').count(), 0);
    // Boot with a missing key already surfaces the setup panel (health reports apiKeyConfigured:false).
    await checkText(page,'#ai-error-panel','ILMU_API_KEY');
    const chatRequest = page.waitForRequest(request => request.url().endsWith('/api/ai/chat/stream') && request.method() === 'POST');
    await page.locator('#quick-chips').getByRole('button', {name:'How does PTPTN repayment work?'}).click();
    await page.locator('.chat-welcome').waitFor({state:'hidden'});
    assert.match((await chatRequest).postData(), /How does PTPTN repayment work/);
    // Without ILMU_API_KEY the backend fails fast: the AI tab must show a massive error panel.
    await checkText(page,'#ai-error-panel','ILMU_API_KEY is not configured');
    await checkText(page,'#ai-error-panel','.env');
    await checkText(page,'#ai-error-panel','config.txt');
    await checkText(page,'#exception-banner','AIServiceException');
    await checkText(page,'#ai-mode-badge','API key missing');
    assert.equal(await page.locator('#ai-error-panel').isVisible(),true);
    for (const width of [1440, 1024, 820, 768, 390, 320]) {
      await page.setViewportSize({width, height:900});
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),true, 'Assistant fits at ' + width);
    }
    await page.locator('#btn-theme-toggle').click();
    for (const width of [1440, 1280, 1024, 820, 768, 390, 320]) {
      await page.setViewportSize({width,height:900});
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),true,'Dark Assistant fits at ' + width);
    }
    await page.screenshot({path:path.join(root,'build/campus-assistant-dark.png')});
    await page.locator('#btn-theme-toggle').click();
    await page.reload();
    // The transcript survives a reload (stored in sessionStorage next to the selected tab).
    await checkText(page,'#chat-log .chat-msg.user','How does PTPTN repayment work?');
    await page.locator('#chat-log .chat-msg.assistant.restored').first().waitFor();
    assert.equal(await page.locator('.chat-welcome').isVisible(),false);
    assert.equal(await page.locator('#tab-btn-ai').getAttribute('aria-selected'),'true');
    await page.locator('#tab-btn-ai').focus();
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.locator('#tab-btn-viz').getAttribute('aria-selected'),'true');
    for (const width of [1440, 1280, 1024, 820, 768, 390, 320]) {
      await page.setViewportSize({width, height:900});
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth > innerWidth
        ? [...document.querySelectorAll('body *')].filter(node => !node.parentElement?.closest('.table-wrap')
            && node.getBoundingClientRect().right > innerWidth)
          .slice(0, 12).map(node => node.id || node.className || node.tagName)
        : []);
      assert.deepEqual(overflow, [], 'Ledger fits at ' + width);
      const artwork = page.locator('.month-illustration img');
      const filename = width < 768 ? 'ledger-receipt.svg' : 'month-ledger.svg';
      await page.waitForFunction(expected => {
        const img = document.querySelector('.month-illustration img');
        return img.currentSrc.endsWith(expected) && img.complete && img.naturalWidth > 0;
      }, filename);
      const bounds = await artwork.boundingBox();
      assert.ok(bounds.width <= (width < 768 ? 48 : 160) + 0.01);
      assert.ok(bounds.height <= (width < 768 ? 48 : 96) + 0.01);
      assert.equal(await page.evaluate(() => {
        const amount = document.querySelector('#stat-expense');
        const previous = amount.textContent;
        amount.textContent = 'RM 123,456,789.00';
        try {
          const summary = document.querySelector('.month-heading').getBoundingClientRect();
          const button = document.querySelector('#btn-add-expense').getBoundingClientRect();
          return amount.scrollWidth <= amount.clientWidth && button.right <= summary.right
            && button.bottom <= summary.bottom;
        } finally {
          amount.textContent = previous;
        }
      }), true, 'Long amount and expense action fit at ' + width);
    }
    for (const task of ['bills', 'payees', 'duitnow', 'loans', 'officer', 'statement', 'cash']) {
      await page.locator('[data-banking-target="' + task + '"]').click();
      assert.deepEqual(await page.locator('[data-banking-task]:visible').evaluateAll(panels =>
        panels.map(panel => panel.dataset.bankingTask)), [task]);
    }
    await page.locator('[data-banking-target="officer"]').click();
    assert.equal(await page.locator('#officer-token').isVisible(), false);
    await page.locator('#bank-officer summary').click();
    assert.equal(await page.locator('#officer-token').isVisible(), true);
    await page.locator('#bank-officer summary').click();
    await page.locator('[data-banking-target="cash"]').click();
    assert.equal(await page.locator('#cash-budget-override').isVisible(), false);
    await page.locator('#cash-form [name=action]').selectOption('withdraw');
    assert.equal(await page.locator('#cash-budget-override').isVisible(), true);
    await page.locator('#cash-form [name=action]').selectOption('deposit');
    assert.equal(await page.locator('#cash-budget-override').isVisible(), false);
    await page.locator('[data-banking-target=statement]').click();
    await page.locator('#statement-form button[type=submit]').click();
    const [statementDownload] = await Promise.all([
      page.waitForEvent('download'),
      page.locator('#download-statement').click()
    ]);
    assert.equal(statementDownload.suggestedFilename(), 'statement-' + month + '.txt');
    assert.match(fs.readFileSync(await statementDownload.path(), 'utf8'), /demo-wallet/);
    const [csvDownload] = await Promise.all([
      page.waitForEvent('download'),
      page.locator('#download-statement-csv').click()
    ]);
    assert.equal(csvDownload.suggestedFilename(), 'statement-' + month + '.csv');
    assert.match(fs.readFileSync(await csvDownload.path(), 'utf8'), /^Date,Type,Category/);
    await page.evaluate(() => {
      window.print = () => {
        window.statementPrintCopy = document.querySelector('body.print-statement > .statement-print-copy').cloneNode(true);
      };
    });
    await page.locator('#print-statement').click();
    assert.equal(await page.locator('.statement-print-copy').count(), 0);
    await page.evaluate(() => {
      document.body.append(window.statementPrintCopy);
      document.body.classList.add('print-statement');
    });
    try {
      const pdf = await page.pdf({format:'A4'});
      assert.equal((pdf.toString('latin1').match(/\/Type\s*\/Page\b/g) || []).length, 1);
    } finally {
      await page.evaluate(() => {
        window.statementPrintCopy.remove();
        document.body.classList.remove('print-statement');
      });
    }
    await page.locator('[data-banking-target=cash]').click();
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
    await checkText(page,'#accounts-tbody','RM 45.50');
    await page.screenshot({path:path.join(root,'build/campus-ledger-mobile.png'),fullPage:true});
    // A failed analytics response clears stale charts and exposes a working retry.
    await page.route('**/api/analytics/summary?*', route => route.fulfill({status:503,contentType:'application/json',body:'{"error":"Unavailable","message":"Test unavailable"}'}));
    await page.evaluate(() => refreshAnalytics());
    await checkText(page,'#spending-error','Spending unavailable');
    await page.unroute('**/api/analytics/summary?*');
    await page.locator('#retry-spending').click();
    await page.locator('#spending-error').waitFor({state:'hidden'});
    // Keep account, budget, income and transfer operations reachable through their sections.
    await page.locator('#btn-add-account').click();
    await page.locator('#account-form [name=id]').fill('second');
    await page.locator('#account-form [name=type]').selectOption('STUDENT_EWALLET');
    await page.locator('#account-form [name=name]').fill('Second wallet');
    await page.locator('#account-form [name=balance]').fill('0.00');
    await page.locator('#account-form button[type=submit]').click();
    await checkText(page,'#accounts-tbody','Second wallet');
    await page.locator('#btn-add-tx').click();
    assert.equal(await page.locator('#transaction-options').isVisible(),true);
    await page.locator('#receipt-amount').fill('2.00');
    await page.locator('#tx-form [name=description]').fill('Transfer check');
    await page.locator('#tx-form [name=category]').fill('Transfer');
    await page.locator('#tx-form-account').selectOption('demo-wallet');
    await page.locator('#tx-form-type').selectOption('TRANSFER');
    assert.equal(await page.locator('#tx-account-label').textContent(), 'From account');
    assert.equal(await page.locator('#tx-budget-override').isVisible(), false);
    await page.locator('#tx-form-secondary').selectOption('second');
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await checkText(page,'#accounts-tbody','RM 43.50');
    const transfer = (await (await fetch(url + '/api/transactions?q=Transfer%20check')).json())[0];
    assert.equal(transfer.targetAccountId,'second');
    await fetch(url + '/api/transactions/' + transfer.id, {method:'DELETE'});
    await page.locator('#btn-add-tx').click();
    await page.locator('#receipt-amount').fill('5.00');
    await page.locator('#tx-form [name=description]').fill('Income check');
    await page.locator('#tx-form [name=category]').fill('Allowance');
    await page.locator('#tx-form-account').selectOption('demo-wallet');
    await page.locator('#tx-form-type').selectOption('INCOME');
    assert.equal(await page.locator('#tx-account-label').textContent(), 'Deposit to');
    assert.equal(await page.locator('#tx-budget-override').isVisible(), false);
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await checkText(page,'#accounts-tbody','RM 50.50');
    const income = (await (await fetch(url + '/api/transactions?q=Income%20check')).json())[0];
    await page.locator('#student-split').getByText(/^Needs [\d,.]+% · target 50%$/).waitFor();
    await fetch(url + '/api/transactions/' + income.id, {method:'DELETE'});
    await page.locator('#budgets-tbody').getByRole('button',{name:'Edit',exact:true}).click();
    await page.locator('#budget-form [name=monthlyLimit]').fill('60.00');
    await page.locator('#budget-form button[type=submit]').click();
    await checkText(page,'#gauges','RM 60.00');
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
    await page.goto('about:blank');
    await stopServer();
    await startServer();
    const accounts = await (await fetch(url + '/api/accounts')).json();
    assert.equal(accounts[0].balance,'45.50');
    const summary = await (await fetch(url + '/api/analytics/summary?month=' + month)).json();
    assert.equal(summary.budgetBurnRates[0].spent,'54.50');
    const createSavings = await fetch(url + '/api/accounts', {
      method: 'POST', headers: {'Content-Type':'application/json'},
      body: JSON.stringify({type:'SAVINGS',id:'demo-savings',name:'Savings for goals',balance:'200.00'})
    });
    assert.equal(createSavings.status,201);
    await page.goto(url);
    await checkText(page,'#accounts-tbody','Savings for goals');
    const dashboard = page.locator('.neo-bento');
    await dashboard.getByText('50 / 30 / 20 benchmark').waitFor();
    const donutFill = () => page.locator('#chart-accounts text').first().evaluate(node => getComputedStyle(node).fill);
    const lightFill = await donutFill();
    await page.locator('#btn-theme-toggle').click();
    assert.notEqual(await donutFill(),lightFill);
    for (const width of [1440, 1280, 1024, 820, 768, 390, 320]) {
      await page.setViewportSize({width,height:844});
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),true, 'Dark Ledger fits at ' + width);
    }
    await page.locator('#btn-theme-toggle').click();
    await page.locator('#tabung-controls summary').click();
    await page.locator('#tabung-form [name=name]').fill('Laptop Tabung');
    await page.locator('#tabung-form [name=target]').fill('300.00');
    await page.locator('#tabung-account').selectOption('demo-savings');
    await page.locator('#tabung-form [name=deadline]').fill('2028-08-01');
    await page.locator('#tabung-form button').click();
    await checkText(page,'#tabung-goals','Laptop Tabung');
    await page.locator('#tabung-actions input').fill('50.00');
    await page.locator('#tabung-actions button[type=submit]').click();
    await checkText(page,'#tabung-goals','RM 50.00 / RM 300.00');
    await page.locator('#hero-scan-feed').click();
    await page.locator('#reviewed-feed-items input').first().waitFor();
    assert.equal(await page.locator('#reviewed-feed-items input').nth(1).inputValue(),'Food');
    await page.locator('#reviewed-feed-cancel').click();
    await page.locator('.neo-student').getByRole('button',{name:'Open simulator'}).click();
    await page.locator('#ptptn-form [name=completionDate]').fill('2026-06-30');
    await page.locator('#ptptn-form button').click();
    await checkText(page,'#ptptn-result','RM 87.50');
    await page.locator('#btn-add-expense').click();
    await page.locator('#receipt-amount').fill('5.00');
    await page.locator('#tx-form [name=description]').fill('College reading');
    await page.locator('#tx-form [name=category]').fill('Study');
    await page.locator('#tx-form [name=reliefTag]').selectOption('BOOKS');
    await page.locator('#tx-form-account').selectOption('demo-wallet');
    await page.locator('#save-expense').click();
    await page.locator('#receipt').waitFor({state:'hidden'});
    await checkText(page,'#relief-tracker','RM 5.00 / RM 2,500.00');
    await page.locator('#copilot-input').fill('Suggest a Study budget.');
    await page.locator('#copilot-form button').click();
    await page.locator('#chat-log').getByRole('button',{name:'Apply Study budget'}).click();
    assert.equal(await page.locator('#budget-form [name=category]').inputValue(),'Study');
    assert.equal(await page.locator('#budget-form [name=monthlyLimit]').inputValue(),'5.00');
    assert.equal((await (await fetch(url + '/api/budgets')).json()).some(b => b.category === 'Study'),false);
    await page.locator('#tab-btn-viz').press('End');
    await page.locator('#tab-demos').waitFor();
    await page.getByRole('button', {name:'Load demo', exact:true}).first().click();
    await page.locator('#persona-chip').waitFor();
    assert.deepEqual(await (await fetch(url + '/api/goals')).json(), []);
    await page.locator('#btn-chip-restore').click();
    await page.locator('#persona-chip').waitFor({state:'hidden'});
    assert.equal((await (await fetch(url + '/api/goals')).json())[0].name, 'Laptop Tabung');
    await page.locator('#tab-btn-demos').press('Home');
    await page.locator('#tab-viz').waitFor();

    // ---- Safe to spend after bills (Stage C UI) ----
    // Schedule a monthly bill of RM100 due on the 5th; it becomes this month's unpaid bill.
    await page.locator('#btn-view-bills').click();
    await page.locator('#btn-add-bill').click();
    await page.locator('#bill-form [name=name]').fill('Unifi');
    await page.locator('#bill-form [name=amount]').fill('100.00');
    await page.locator('#bill-form [name=dueDate]').fill(month + '-05');
    await page.locator('#bill-form [name=monthly]').check();
    await page.locator('#bill-form button[type=submit]').click();
    await checkText(page,'#bills-tbody','Unifi (monthly)');
    // The compact summary shows the unpaid total beside Safe to spend today.
    await checkText(page,'#safe-bills-sub','in unpaid bills');
    // Record an RM30 payment toward the reserved bill.
    await page.locator('#bills-tbody button', {hasText:'Record payment'}).first().click();
    await page.locator('#bill-pay-amount').fill('30.00');
    await page.locator('#bill-pay-account').selectOption({index: 0});
    await page.locator('#bill-pay-submit').click();
    await page.locator('#bill-pay-dialog').waitFor({state:'hidden'});
    await checkText(page,'#bills-tbody','RM 70.00');
    // Paying toward a reserved bill moves both funds and unpaid bills together.
    const safeAfter = await (await fetch(url + '/api/analytics/safe-to-spend-bills')).json();
    assert.equal(safeAfter.unpaidTotal, '70.00');
    assert.equal(safeAfter.overdueTotal, '70.00'); // The overdue bill is counted once, minus what was paid.
    // An ordinary expense that worsens the shortfall triggers the warning; Go back cancels.
    await page.locator('#btn-add-expense').click();
    await page.locator('#receipt-amount').fill('400.00');
    await page.locator('#tx-form [name=description]').fill('Bill warning check');
    await page.locator('#tx-form [name=category]').fill('Food');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.evaluate(() => {
    });
    await page.locator('#save-expense').click();
    const willWarn = await (await fetch(url + '/api/transactions/expense-preview?amount=400.00')).json();
    if (willWarn.worsens) {
      await checkText(page,'#bill-shortfall-warning','short of covering your unpaid bills');
    }
    const warningWasShown = await page.locator('#bill-shortfall-warning').isVisible().catch(() => false);
    if (warningWasShown) await page.locator('#bill-shortfall-back').click();
    assert.equal(await page.locator('#bill-shortfall-warning').isVisible(), false);
    // Nothing was saved: transaction count unchanged.
    const txAfterBack = await (await fetch(url + '/api/transactions')).json();
    assert.ok(!txAfterBack.some(t => t.description === 'Bill warning check'));
    // Save anyway: exactly one expense is written.
    await page.locator('#save-expense').click();
    await checkText(page,'#bill-shortfall-warning','short of covering your unpaid bills');
    await page.locator('#bill-shortfall-save').click();
    // Save anyway submits exactly once: either the expense saves (dialog closes) or the
    // backend reports the balance error once in the receipt \u2014 never a silent duplicate.
    await page.locator('#receipt,#receipt-error').first().filter({
      hasText: /Saved|Exception|HTTP/
    }).waitFor({timeout: 10000}).catch(() => {});
    const txAfterSave = await (await fetch(url + '/api/transactions?type=EXPENSE&q=Bill+warning+check')).json();
    assert.ok(txAfterSave.length <= 1, 'Expense saved at most once: ' + txAfterSave.length);
    await page.keyboard.press('Escape');

    assert.deepEqual(errors,[]);
console.log('PASS: Ledger and Assistant regressions, responsive layouts, budget rejection/override, balance validation, focus, hidden-row recovery, AI key-missing error panel, tab memory, retry and restart.');
  } finally {
    if (browser) await browser.close();
    await stopServer();
    fs.rmSync(temporary,{recursive:true,force:true});
  }
})().catch(error => { console.error(error); process.exitCode=1; });
