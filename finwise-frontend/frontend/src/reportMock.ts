import type { AlertConfig } from './alerts';
import { mockAlertRequest } from './alertMock';
import { mockBankGet, mockBankProfile } from './bankMock';
import { dateLabel } from './banking';
import { mockDebtList, mockFinanceHealth } from './debtMock';
import { isoDay } from './sectionC';
import type { Spending } from './sectionC';

const sectionNames = {
    spending: 'Chi tiêu theo danh mục',
    budget: 'Ngân sách và thực tế',
    debt: 'Tình hình nợ hiện tại',
    net_worth: 'Tài sản ròng hiện tại',
};
type Section = keyof typeof sectionNames;
type ReportInput = { format: 'pdf' | 'xlsx'; from: string; to: string; sections: Section[]; accountIds: string[] };
type Table = { title: string; headings: string[]; rows: (string | number)[][] };
type Job = {
    id: string; profile: string; format: ReportInput['format']; createdAt: string;
    fileName: string; expiresAt: string; status: 'processing' | 'ready' | 'failed';
    file?: Blob; errorMessage?: string;
};
const jobs = new Map<string, Job>();
const ok = (data: unknown, status = 200) => ({ status, body: { data } });
const fail = (status: number, code: string, message: string) => ({ status, body: { error: { code, message } } });
const missing = () => fail(404, 'NOT_FOUND', 'Báo cáo không tồn tại hoặc đã hết hạn.');

function day(value: string) {
    const date = new Date(`${value}T12:00:00`);
    return Number.isNaN(date.getTime()) || isoDay(date) !== value ? null : date;
}

function reportTables(input: ReportInput): Table[] {
    const { from, to, sections, accountIds } = input;
    const params = new URLSearchParams({ period: 'custom', dateFrom: from, dateTo: to });
    accountIds.forEach((id) => params.append('accountId', id));
    const spending = (mockBankGet(`/analytics/spending?${params}`)?.body as { data: Spending }).data;
    const debts = mockDebtList();
    const { netWorth } = mockFinanceHealth(debts);
    const config = (mockAlertRequest('/alert-settings', 'GET')?.body as { data: AlertConfig }).data;
    const months = (Number(to.slice(0, 4)) - Number(from.slice(0, 4))) * 12 + Number(to.slice(5, 7)) - Number(from.slice(5, 7)) + 1;
    const tables: Record<Section, Omit<Table, 'title'>> = {
        spending: {
            headings: ['Danh mục', 'Chi tiêu (VND)', 'Giao dịch'],
            rows: [
                ...spending.byCategory.map(({ category, amount, transactionCount }) => [category.name, amount, transactionCount]),
                ['Tổng chi tiêu', spending.total, spending.byCategory.reduce((sum, item) => sum + item.transactionCount, 0)],
            ],
        },
        budget: {
            headings: ['Danh mục', 'Ngân sách (VND)', 'Thực tế (VND)', 'Còn lại (VND)'],
            rows: config.settings.budget.categories.map(({ categoryId, name, monthlyLimit }) => {
                const actual = spending.byCategory.find(({ category }) => category.id === categoryId)?.amount ?? 0;
                const limit = monthlyLimit * months;
                return [name, limit, actual, limit - actual];
            }),
        },
        debt: {
            headings: ['Khoản nợ', 'Dư nợ (VND)', 'Trả mỗi tháng (VND)'],
            rows: [
                ...debts.debts.map((debt) => [debt.name, debt.remaining, debt.monthlyPayment ?? 0]),
                ['Tổng', debts.summary.remaining, debts.summary.monthlyMinimum],
            ],
        },
        net_worth: {
            headings: ['Chỉ số', 'Số tiền (VND)'],
            rows: [['Tài sản', netWorth.assets], ['Dư nợ', netWorth.liabilities], ['Tài sản ròng', netWorth.value]],
        },
    };
    return sections.map((section) => ({ title: sectionNames[section], ...tables[section] }));
}

async function makeFile(input: ReportInput, tables: Table[]) {
    const title = 'Báo cáo tài chính Finwise (demo)';
    const period = `${dateLabel(input.from)} – ${dateLabel(input.to)}`;
    const scope = input.accountIds.length ? 'Chi tiêu theo tài khoản đã lọc. Ngân sách, dư nợ và tài sản ròng tính trên toàn hồ sơ.' : 'Tất cả tài khoản';
    const budgetNote = input.sections.includes('budget') ? 'Ngân sách tính theo mức hiện tại nhân số tháng trong kỳ.' : '';
    if (input.format === 'xlsx') {
        const { default: writeExcel } = await import('write-excel-file/browser');
        return writeExcel([
            { sheet: 'Báo cáo', columns: [{ width: 84 }], data: [[title], [period], [scope], ...(budgetNote ? [[budgetNote]] : [])] },
            ...tables.map(({ title, headings, rows }) => ({
                sheet: title, columns: headings.map((_, index) => ({ width: index === 0 ? 34 : 23 })),
                data: [headings.map((value) => ({ value, fontWeight: 'bold' as const })), ...rows],
            })),
        ]).toBlob();
    }
    const [{ default: pdfMake }, { default: fonts }] = await Promise.all([
        import('pdfmake/build/pdfmake.min.js'), import('pdfmake/build/vfs_fonts.js'),
    ]);
    pdfMake.addVirtualFileSystem(fonts);
    return pdfMake.createPdf({
        content: [
            { text: title, fontSize: 20, bold: true, margin: [0, 0, 0, 12] },
            { text: [period, scope, budgetNote].filter(Boolean).join('\n'), margin: [0, 0, 0, 10] },
            ...tables.flatMap(({ title, headings, rows }) => [
                { text: title, bold: true, fontSize: 14, margin: [0, 14, 0, 6] },
                { layout: 'lightHorizontalLines', table: {
                    headerRows: 1, widths: ['*', ...headings.slice(1).map(() => 'auto')],
                    body: [headings.map((text) => ({ text, bold: true })), ...rows.map((row) => row.map((value) => typeof value === 'number'
                        ? value.toLocaleString('vi-VN') : value))],
                } },
            ]),
        ],
    }).getBlob();
}

export function createMockReport(input: ReportInput) {
    const from = day(input.from);
    const to = day(input.to);
    if (!from || !to || to < from) return fail(422, 'OUT_OF_RANGE', 'Chọn khoảng ngày hợp lệ.');
    const limit = new Date(from);
    limit.setFullYear(limit.getFullYear() + 1);
    if (to >= limit) return fail(422, 'OUT_OF_RANGE', 'Báo cáo hỗ trợ khoảng thời gian tối đa 12 tháng.');
    if (!['pdf', 'xlsx'].includes(input.format) || !input.sections?.length || input.sections.some((key) => !Object.hasOwn(sectionNames, key))
        || !Array.isArray(input.accountIds)) return fail(422, 'VALIDATION_ERROR', 'Chọn định dạng và nội dung báo cáo hợp lệ.');
    const now = new Date();
    for (const [id, job] of jobs) {
        if (job.expiresAt <= now.toISOString()) jobs.delete(id);
    }
    const profile = mockBankProfile();
    const job: Job = {
        id: crypto.randomUUID(), profile, format: input.format, status: 'processing', createdAt: now.toISOString(),
        fileName: `finwise-bao-cao-${input.from}-${input.to}.${input.format}`,
        expiresAt: new Date(now.getTime() + 86_400_000).toISOString(),
    };
    const tables = reportTables(input);
    jobs.set(job.id, job);
    void makeFile(input, tables).then((file) => {
        job.file = file;
        job.status = 'ready';
    }).catch(() => {
        job.errorMessage = 'Không tạo được tệp báo cáo. Vui lòng thử lại.';
        job.status = 'failed';
    });
    return ok({ id: job.id, status: job.status, format: job.format, createdAt: job.createdAt }, 201);
}

export function readMockReport(path: string) {
    const [, , id, action] = path.split('/');
    const job = jobs.get(id);
    if (!job || job.profile !== mockBankProfile() || job.expiresAt <= new Date().toISOString()) return missing();
    if (action === 'download') {
        return job.file ? { status: 200, body: job.file } : fail(409, 'CONFLICT', 'Báo cáo chưa sẵn sàng.');
    }
    return ok({
        id, status: job.status, format: job.format, fileName: job.fileName,
        sizeBytes: job.file?.size, expiresAt: job.expiresAt, errorMessage: job.errorMessage ?? null,
    });
}
