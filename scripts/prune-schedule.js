// Removes completed schedule days older than data.retentionDays (default 2). Run daily by .github/workflows/cleanup-schedule.yml
const fs = require('fs'), path = require('path');
const P = require(path.join(__dirname, '..', 'docs', 'parser.js'));
const file = path.join(__dirname, '..', 'docs', 'data', 'schedule.json');
const d = JSON.parse(fs.readFileSync(file, 'utf8'));
const n = P.prune(d);
if (n > 0) { d.updated = new Date().toISOString(); fs.writeFileSync(file, JSON.stringify(d)); }
console.log('Removed ' + n + ' completed vessel-day(s).');
