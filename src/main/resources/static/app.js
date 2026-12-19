// 工作台逻辑：提交提问、渲染判定、图表与数据表。
// 图表用手写 SVG 之外的纯 DOM 条形，避免引入外部依赖（离线可用）。

const form = document.getElementById('ask-form');
const tokenInput = document.getElementById('token');
const panels = {
  verdict: document.getElementById('verdict-panel'),
  chart: document.getElementById('chart-panel'),
  sql: document.getElementById('sql-panel'),
  table: document.getElementById('table-panel'),
};

function authHeaders() {
  return {
    'Content-Type': 'application/json',
    Authorization: 'Bearer ' + tokenInput.value,
  };
}

form.addEventListener('submit', async (event) => {
  event.preventDefault();
  const payload = {
    question: document.getElementById('question').value,
    metric: document.getElementById('metric').value,
    dimension: document.getElementById('dimension').value || null,
    table: document.getElementById('metric').value === '不良率' ? 'line_output' : 'search_event',
    filters: [],
  };
  try {
    const response = await fetch('/api/analyze', {
      method: 'POST',
      headers: authHeaders(),
      body: JSON.stringify(payload),
    });
    if (!response.ok) {
      const error = await response.json();
      renderFailure(error.error || ('HTTP ' + response.status));
      return;
    }
    render(await response.json(), response.headers.get('X-Request-Id'));
  } catch (error) {
    renderFailure('无法连接到分析服务：' + error.message);
  }
});

// 规则审批：批准后才会参与生成，所以必须让人看到「未批准」这个状态。
document.getElementById('load-patches').addEventListener('click', loadPatches);

async function loadPatches() {
  const response = await fetch('/api/patches', { headers: authHeaders() });
  const list = document.getElementById('patch-list');
  list.replaceChildren();
  if (!response.ok) {
    const item = document.createElement('li');
    item.textContent = '无法读取规则：HTTP ' + response.status;
    list.appendChild(item);
    return;
  }
  const patches = await response.json();
  if (patches.length === 0) {
    const item = document.createElement('li');
    item.textContent = '暂无规则补充。';
    list.appendChild(item);
    return;
  }
  patches.forEach((patch) => {
    const item = document.createElement('li');
    item.className = 'patch';

    const text = document.createElement('div');
    const title = document.createElement('strong');
    title.textContent = patch.target;
    const state = document.createElement('span');
    state.className = 'patch-state ' + (patch.approved ? 'approved' : 'pending');
    state.textContent = patch.approved ? '已批准' : '待审批';
    const desc = document.createElement('p');
    desc.textContent = patch.description;
    const source = document.createElement('small');
    source.textContent = '来源：' + patch.sourceFailure;
    text.append(title, state, desc, source);

    item.appendChild(text);
    if (!patch.approved) {
      item.appendChild(patchButton('批准', 'approve', patch.id));
      item.appendChild(patchButton('拒绝', 'reject', patch.id));
    }
    list.appendChild(item);
  });
}

function patchButton(label, action, id) {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'quiet';
  button.textContent = label;
  button.addEventListener('click', async () => {
    await fetch('/api/patches', {
      method: 'POST',
      headers: authHeaders(),
      body: JSON.stringify({ id, action }),
    });
    loadPatches();
  });
  return button;
}

function render(data, requestId) {
  Object.values(panels).forEach((panel) => { panel.hidden = false; });

  // 章上只写一件事：这份报告能不能用。
  const stamp = document.getElementById('stamp');
  const usable = data.trusted;
  stamp.textContent = usable ? '可信' : (data.verdict === 'PARTIAL' ? '部分通过' : '不可信');
  stamp.className = 'stamp ' + (
    usable ? 'passed' : data.verdict === 'PARTIAL' ? 'partial' : 'failed');

  document.getElementById('gate-state').textContent = data.gatePassed ? '通过' : '未通过';
  document.getElementById('review-state').textContent = labelVerdict(data.verdict);
  document.getElementById('trusted-state').textContent = usable ? '是' : '否';
  // 请求 ID 是排查一次调用的唯一线索，必须显示出来。
  document.getElementById('intent-source').textContent =
    data.intentSource === 'LLM' ? '模型解析' : '显式参数';
  document.getElementById('request-id').textContent = requestId || '（未返回）';

  const reasons = document.getElementById('reasons');
  reasons.replaceChildren();
  [...data.gateReasons, ...data.reviewReasons].forEach((reason) => {
    const item = document.createElement('li');
    item.textContent = reason;
    reasons.appendChild(item);
  });

  document.getElementById('next-action').textContent = data.nextAction || '';

  document.getElementById('sql').textContent = data.sql || '（无）';
  document.getElementById('metric-expression').textContent =
    data.metricName ? `${data.metricName} = ${data.metricExpression}` : '（未指定指标）';

  const filters = document.getElementById('required-filters');
  filters.replaceChildren();
  (data.requiredFilters || []).forEach((filter) => {
    const item = document.createElement('li');
    item.textContent = '强制过滤：' + filter;
    filters.appendChild(item);
  });

  renderChart(data.columns, data.rows);
  renderTable(data.columns, data.rows);
}

function labelVerdict(verdict) {
  return { PASSED: '通过', PARTIAL: '部分通过', FAILED: '失败' }[verdict] || verdict;
}

function renderChart(columns, rows) {
  const container = document.getElementById('chart');
  container.replaceChildren();
  if (!rows || rows.length === 0) {
    container.textContent = '没有可绘制的数据。';
    return;
  }

  // 第一列当作标签，最后一列当作数值。
  const labelIndex = 0;
  const valueIndex = columns.length - 1;
  const values = rows.map((row) => Number(row[valueIndex]) || 0);
  const max = Math.max(...values, 0) || 1;

  rows.forEach((row, index) => {
    const rowElement = document.createElement('div');
    rowElement.className = 'bar-row';

    const label = document.createElement('span');
    label.className = 'bar-label';
    label.textContent = String(row[labelIndex]);

    const track = document.createElement('div');
    track.className = 'bar-track';
    const fill = document.createElement('div');
    fill.className = 'bar-fill';
    fill.style.width = `${(values[index] / max) * 100}%`;
    track.appendChild(fill);

    const value = document.createElement('span');
    value.className = 'bar-value';
    value.textContent = formatNumber(row[valueIndex]);

    rowElement.append(label, track, value);
    container.appendChild(rowElement);
  });
}

function renderTable(columns, rows) {
  const table = document.getElementById('result-table');
  table.replaceChildren();

  const head = document.createElement('thead');
  const headRow = document.createElement('tr');
  columns.forEach((column) => {
    const cell = document.createElement('th');
    cell.textContent = column;
    headRow.appendChild(cell);
  });
  head.appendChild(headRow);

  const body = document.createElement('tbody');
  rows.forEach((row) => {
    const tr = document.createElement('tr');
    row.forEach((value) => {
      const td = document.createElement('td');
      td.textContent = formatNumber(value);
      tr.appendChild(td);
    });
    body.appendChild(tr);
  });

  table.append(head, body);
}

function formatNumber(value) {
  if (value === null || value === undefined) {
    return '—';
  }
  if (typeof value === 'number') {
    return Number.isInteger(value) ? String(value) : value.toFixed(4);
  }
  return String(value);
}

function renderFailure(message) {
  Object.values(panels).forEach((panel) => { panel.hidden = true; });
  const stamp = document.getElementById('stamp');
  panels.verdict.hidden = false;
  stamp.textContent = '服务不可用';
  stamp.className = 'stamp blocked';
  document.getElementById('gate-state').textContent = '—';
  document.getElementById('review-state').textContent = '—';
  document.getElementById('trusted-state').textContent = '否';
  const reasons = document.getElementById('reasons');
  reasons.replaceChildren();
  const item = document.createElement('li');
  item.textContent = message;
  reasons.appendChild(item);
}
