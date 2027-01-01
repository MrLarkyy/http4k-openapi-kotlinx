// Load test of the reference service. One iteration places an order, reads it, pays it and reads the payment.
// Iterations start at a fixed rate, however long the service takes to answer.
import { check } from 'k6';
import exec from 'k6/execution';
import http from 'k6/http';

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:8080';
const RATE = Number(__ENV.RATE || 50);
const DURATION = __ENV.DURATION || '1m';
const WARMUP = __ENV.WARMUP || '30s';
const CUSTOMERS = 1000;
const REQUESTS = ['place_order', 'read_order', 'pay_order', 'read_payment'];

function arrivals(duration, startTime) {
    return {
        executor: 'constant-arrival-rate',
        rate: RATE,
        timeUnit: '1s',
        duration,
        startTime,
        preAllocatedVUs: Math.max(20, Math.ceil(RATE / 2)),
        maxVUs: Math.max(100, RATE * 2),
    };
}

// The thresholds select the measured scenario, so the warm-up counts towards none of them.
const thresholds = {
    'http_req_failed{scenario:load}': ['rate<0.01'],
    'checks{scenario:load}': ['rate==1'],
    'dropped_iterations{scenario:load}': ['count==0'],
    // These two cannot fail: naming a threshold is what puts a figure of its own into the summary.
    'http_reqs{scenario:load}': ['count>=0'],
};
for (const name of REQUESTS) {
    thresholds[`http_req_duration{scenario:load,name:${name}}`] = ['max>=0'];
}

export const options = {
    scenarios: {
        warmup: arrivals(WARMUP, '0s'),
        load: arrivals(DURATION, WARMUP),
    },
    summaryTrendStats: ['med', 'p(90)', 'p(95)', 'p(99)', 'max'],
    thresholds,
};

export function setup() {
    // Keeps the idempotency keys of this run apart from those of earlier runs against the same service.
    return { runId: `load-${Date.now()}` };
}

function customerId(iteration) {
    return `00000000-0000-4000-8000-${String(iteration % CUSTOMERS).padStart(12, '0')}`;
}

// The response when it has the expected status, otherwise null and a failed check.
function expect(name, status, response) {
    return check(response, { [`${name} answers ${status}`]: (r) => r.status === status }) ? response : null;
}

function get(name, path) {
    return expect(name, 200, http.get(`${BASE_URL}${path}`, { tags: { name } }));
}

function post(name, path, key, body) {
    const headers = { 'Idempotency-Key': key };
    if (body !== null) {
        headers['Content-Type'] = 'application/json';
    }
    return expect(name, 201, http.post(`${BASE_URL}${path}`, body, { headers, tags: { name } }));
}

export default function (data) {
    const iteration = exec.scenario.iterationInTest;
    const key = `${data.runId}-${exec.scenario.name}-${iteration}`;
    const order = JSON.stringify({
        customerId: customerId(iteration),
        lines: [{ sku: 'SKU-1', quantity: 2, unitPrice: { minorUnits: 1250, currency: 'EUR' } }],
    });

    const placed = post('place_order', '/orders', `${key}-place`, order);
    if (placed === null) {
        return;
    }
    const path = `/orders/${placed.json('id')}`;
    get('read_order', path);
    if (post('pay_order', `${path}/payment`, `${key}-pay`, null) !== null) {
        get('read_payment', `${path}/payment`);
    }
}
