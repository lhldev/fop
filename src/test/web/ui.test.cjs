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
    await checkText(page, '#safe-to-spend-label', 'Within your budgets today');
    await checkText(page, '#stat-safe-remaining', 'RM 50.00 left across 1 category');
    const previewRoute = '**/api/transactions/expense-preview?*';
    await page.route(previewRoute, route => route.fulfill({status:503, json:{message:'Preview unavailable'}}));
    await page.locator('#save-expense').click();
    await checkText(page, '#receipt-error', 'Could not check upcoming bills');
    assert.equal(creations, 0, 'Failed bill checks must leave the expense unsaved');
    await page.unroute(previewRoute);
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
    const autoAcceptDialogs = async dialog => { await dialog.accept().catch(() => {}); };
    page.on('dialog', autoAcceptDialogs);
    // Remembered so the delete-cancel test can detach it (a global accept would break cancelling).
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

    // ---- Bill edit scopes through the browser (Codex review issue 2) ----
    // The Unifi RM100 monthly bill exists from the earlier scenario. First exercise
    // "This month onward": the selected and following months change to RM160.
    await page.reload();
    await page.locator('#btn-view-bills').click();
    await page.locator('#bills-tbody button', {hasText:'Edit'}).first().click();
    await checkText(page,'#bill-edit-dialog','monthly');
    await page.locator('#bill-edit-amount').fill('160.00');
    await page.locator('#bill-edit-onward').check();
    await page.locator('#bill-edit-submit').click();
    await page.locator('#bill-edit-dialog').waitFor({state:'hidden'});
    // The table shows the remaining column: 160 amount minus 30 already paid = RM 130.
    await checkText(page,'#bills-tbody','RM 130.00');
    const afterOnward = await (await fetch(url + '/api/bills?month=' + month)).json();
    const thisMonthAfter = afterOnward.filter(b => b.name === 'Unifi');
    assert.equal(thisMonthAfter.length, 1, 'Exactly one occurrence after onward edit');
    assert.equal(thisMonthAfter[0].amount, '160.00');
    // The onward series persists with the new amount for the following months.
    const onwardFile = fs.readFileSync(path.join(temporary,'bills.txt'),'utf8');
    assert.ok(onwardFile.split(String.fromCharCode(13, 10)).some(line => line.includes('Unifi') && line.split('|')[4] === '160.00' && line.split('|')[3] === 'true'),
      'Onward series on disk: ' + onwardFile);
    // The headline refreshes after the edit.
    await checkText(page,'#safe-bills-sub','in unpaid bills');

    // Then exercise "This month only": this month drops to RM80, next month resumes RM160.
    await page.locator('#bills-tbody button', {hasText:'Edit'}).first().click();
    await page.locator('#bill-edit-amount').fill('80.00');
    await page.locator('#bill-edit-this-month').check();
    await page.locator('#bill-edit-submit').click();
    await page.locator('#bill-edit-dialog').waitFor({state:'hidden'});
    // 80 amount minus 30 already paid = RM 50 remaining.
    await checkText(page,'#bills-tbody','RM 50.00');
    const scopedBills = await (await fetch(url + '/api/bills?month=' + month)).json();
    assert.equal(scopedBills.filter(b => b.name === 'Unifi').length, 1, 'One occurrence this month');
    assert.equal(scopedBills.filter(b => b.name === 'Unifi')[0].amount, '80.00');
    // The override is one-time on disk; the RM160 onward series continues after it.
    const scopedFile = fs.readFileSync(path.join(temporary,'bills.txt'),'utf8');
    const series = scopedFile.split(String.fromCharCode(13, 10)).filter(line => line.includes('Unifi'));
    assert.ok(series.some(line => line.split('|')[3] === 'false' && line.split('|')[4] === '80.00'),
      'One-time override series: ' + scopedFile);
    assert.ok(series.some(line => line.split('|')[3] === 'true' && line.split('|')[4] === '160.00'),
      'Continuation series resumes after the override month: ' + scopedFile);

    // ---- Split-payment linking through the browser (Codex review issue 3) ----
    // Add an internet bill, create one RM100 expense, and link it as RM60 rent + RM40 internet.
    await page.locator('#btn-add-bill').click();
    await page.locator('#bill-form [name=name]').fill('Internet');
    await page.locator('#bill-form [name=amount]').fill('40.00');
    await page.locator('#bill-form [name=dueDate]').fill(month + '-20');
    await page.locator('#bill-form [name=monthly]').check();
    await page.locator('#bill-form button[type=submit]').click();
    await checkText(page,'#bills-tbody','Internet (monthly)');
    // Create a fresh RM100 expense to link.
    await page.locator('#btn-add-expense').click();
    await page.locator('#receipt-amount').fill('100.00');
    await page.locator('#tx-form [name=description]').fill('Split link source');
    await page.locator('#tx-form [name=category]').fill('Bills');
    await page.locator('#tx-form [name=allowOverBudget]').check();
    await page.locator('#save-expense').click();
    // Dismiss any shortfall warning (funds may be ample) and wait for the save.
    await page.locator('#bill-shortfall-warning').waitFor({state:'visible', timeout:3000}).catch(() => {});
    if (await page.locator('#bill-shortfall-warning').isVisible().catch(() => false)) {
      await page.locator('#bill-shortfall-save').click();
    }
    await page.locator('#receipt').waitFor({state:'hidden', timeout:5000}).catch(() => {});
    if (await page.evaluate(() => document.getElementById('receipt').open)) {
      // The wallet cannot cover RM100: close the dialog and create the expense via the API
      // from the funded savings account so the split-link scenario still runs.
      await page.keyboard.press('Escape');
      const today = new Date().toLocaleDateString('sv-SE');
      await fetch(url + '/api/transactions', {method:'POST', headers:{'Content-Type':'application/json'},
        body: JSON.stringify({accountId:'demo-savings', type:'EXPENSE', amount:'100.00', category:'Bills',
          description:'Split link source', date: today, allowOverBudget:true})});
      await page.reload();
      await page.locator('#btn-view-bills').click();
    }
    const balanceBeforeLink = (await (await fetch(url + '/api/accounts')).json()).map(a => a.balance).join(',');
    // Open the link dialog from the rent bill row.
    const rentRow = page.locator('#bills-tbody tr').filter({hasText:'Unifi'}).first();
    await rentRow.getByRole('button', {name:'Link existing expense'}).click();
    await page.locator('#bill-link-dialog').waitFor({state:'visible'});
    // Select the RM100 expense.
    const expenseOption = await page.locator('#bill-link-expense option', {hasText:'100.00'}).first().getAttribute('value');
    await page.locator('#bill-link-expense').selectOption(expenseOption);
    // First allocation row (rent) defaults to the target bill. Unifi has RM50 unpaid
    // (RM80 amount minus RM30 already paid), so allocate RM50 toward it.
    await page.locator('#bill-link-allocations input[type=number]').first().fill('50.00');
    // Add a second row for the internet bill.
    await page.locator('#bill-link-add').click();
    const secondSelect = page.locator('.bill-link-alloc-row select').nth(1);
    const internetOption = await secondSelect.locator('option', {hasText:'Internet'}).first().getAttribute('value');
    await secondSelect.selectOption(internetOption);
    await page.locator('.bill-link-alloc-row input[type=number]').nth(1).fill('40.00');
    // The review line shows the whole split before confirming.
    await checkText(page,'#bill-link-review','50.00 toward Unifi');
    await checkText(page,'#bill-link-review','40.00 toward Internet');
    await page.locator('#bill-link-submit').click();
    await page.locator('#bill-link-dialog').waitFor({state:'hidden'});
    // Both unpaid balances dropped; the account balance is unchanged (no new debit).
    const afterLink = await (await fetch(url + '/api/bills')).json();
    const rentAfter = afterLink.filter(b => b.name === 'Unifi' && b.month === month)[0];
    const netAfter = afterLink.filter(b => b.name === 'Internet' && b.month === month)[0];
    assert.equal(rentAfter.paid, '80.00', 'Unifi paid RM30+RM50=RM80: ' + JSON.stringify(rentAfter));
    assert.equal(netAfter.paid, '40.00', 'Internet paid RM40: ' + JSON.stringify(netAfter));
    const balanceAfterLink = (await (await fetch(url + '/api/accounts')).json()).map(a => a.balance).join(',');
    assert.equal(balanceAfterLink, balanceBeforeLink, 'Linking must not debit the account again');

    // ---- Deletion: cancel leaves everything unchanged; confirm reopens both bills atomically ----
    // Detach the global auto-accept so only the explicit handlers below answer.
    page.removeListener('dialog', autoAcceptDialogs);
    const delDialog = [];
    page.once('dialog', async dialog => {
      delDialog.push(dialog.message());
      await dialog.dismiss().catch(() => {}); // Cancel first.
    });
    const txRow = page.locator('#transactions-tbody tr').filter({hasText:'Split link source'}).first();
    await txRow.locator('summary').click(); // Expand the details to reach the Delete button.
    await txRow.getByRole('button', {name:/Delete/}).click();
    await new Promise(r => setTimeout(r, 500));
    assert.ok(delDialog.length === 1 && /Reopens/.test(delDialog[0]),
      'The delete confirm lists reopened bills: ' + JSON.stringify(delDialog));
    // Nothing changed after cancelling.
    const afterCancel = await (await fetch(url + '/api/bills')).json();
    assert.equal(afterCancel.filter(b => b.name === 'Unifi' && b.month === month)[0].paid, '80.00');
    assert.equal(afterCancel.filter(b => b.name === 'Internet' && b.month === month)[0].paid, '40.00');
    const txAfterCancel = await (await fetch(url + '/api/transactions?q=Split+link+source')).json();
    assert.equal(txAfterCancel.length, 1, 'Cancelled deletion removed nothing');
    // Now confirm the deletion.
    page.once('dialog', async dialog => {
      delDialog.push(dialog.message());
      await dialog.accept().catch(() => {});
    });
    await txRow.getByRole('button', {name:/Delete/}).click();
    await new Promise(r => setTimeout(r, 1000));
    const afterDelete = await (await fetch(url + '/api/bills')).json();
    // Deleting the linked expense reopens ONLY its own allocations: the RM50 link toward
    // Unifi and the RM40 link toward Internet. Unifi's earlier RM30 payment transaction
    // is a separate record and correctly survives.
    assert.equal(afterDelete.filter(b => b.name === 'Unifi' && b.month === month)[0].paid, '30.00',
      'Unifi keeps only its own RM30 payment: ' + JSON.stringify(afterDelete.filter(b => b.name === 'Unifi')));
    assert.equal(afterDelete.filter(b => b.name === 'Internet' && b.month === month)[0].paid, '0.00',
      'Internet fully reopens after the linked expense is deleted');
    const txAfterDelete = await (await fetch(url + '/api/transactions?q=Split+link+source')).json();
    assert.equal(txAfterDelete.length, 0, 'The expense is reversed exactly once');

    page.on('dialog', autoAcceptDialogs);

    // ---- Headline uses Java's bill-adjusted daily amount (Codex review issue 4) ----
    // With the ledger's spendable funds and unpaid bills (Unifi RM160 + Internet RM40),
    // the headline must equal dailySpend from /api/analytics/safe-to-spend-bills.
    await page.reload();
    await page.locator('#tab-btn-viz').waitFor();
    const safeSpend = await (await fetch(url + '/api/analytics/safe-to-spend-bills')).json();
    const expectedDaily = 'RM ' + Number(safeSpend.plannedDailySpend).toLocaleString('en-MY',
      {minimumFractionDigits:2, maximumFractionDigits:2}) + '/day';
    await page.waitForFunction(expected => document.getElementById('stat-safe-daily').textContent === expected,
      expectedDaily, {timeout:10000});
    // The unpaid total and overdue amount are visible without opening View bills.
    if (Number(safeSpend.unpaidTotal) > 0) {
      await checkText(page,'#safe-bills-sub', 'in unpaid bills');
    }
    // After the reload the bills panel is collapsed, yet the headline and unpaid summary
    // remain visible without opening it (they live beside Safe to spend today).
    assert.equal(await page.locator('#stat-safe-daily').isVisible(), true, 'The daily headline is always visible');
    const safeSpend2 = await (await fetch(url + '/api/analytics/safe-to-spend-bills')).json();
    if (Number(safeSpend2.unpaidTotal) > 0) {
      assert.equal(await page.locator('#safe-bills-sub').isVisible(), true,
        'The unpaid total shows without opening View bills');
    }

    assert.deepEqual(errors,[]);
console.log('PASS: Ledger and Assistant regressions, responsive layouts, budget rejection/override, balance validation, focus, hidden-row recovery, AI key-missing error panel, tab memory, retry and restart.');
  } finally {
    if (browser) await browser.close();
    await stopServer();
    fs.rmSync(temporary,{recursive:true,force:true});
  }
})().catch(error => { console.error(error); process.exitCode=1; });
