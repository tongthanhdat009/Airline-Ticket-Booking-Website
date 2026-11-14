import React, { useState, useEffect } from 'react';
import { FaSearch, FaSyncAlt, FaPlug, FaRedo, FaCheckCircle, FaTimesCircle, FaClock } from 'react-icons/fa';
import Card from '../../components/QuanLy/CardChucNang';
import Toast from '../../components/common/Toast';
import ConfirmDialog from '../../components/common/ConfirmDialog';
import ResponsiveTable from '../../components/common/ResponsiveTable';
import OdooSyncService from '../../services/OdooSyncService';
import { useToast } from '../../hooks/useToast';

const targetLabel = (t) => t === 'direct' ? 'Trực tiếp :8069' : t === 'connector' ? 'Legacy :8090' : t === 'test' ? 'Kiểm tra' : t === 'retry' ? 'Đẩy lại' : (t || '—');

const StatusBadge = ({ success }) => success
  ? <span className="inline-flex items-center gap-1 px-2 py-1 rounded-full text-xs font-semibold bg-green-100 text-green-700"><FaCheckCircle /> Thành công</span>
  : <span className="inline-flex items-center gap-1 px-2 py-1 rounded-full text-xs font-semibold bg-red-100 text-red-700"><FaTimesCircle /> Thất bại</span>;

const QuanLyOdooSync = () => {
  const [status, setStatus] = useState(null);
  const [logs, setLogs] = useState([]);
  const [loading, setLoading] = useState(false);
  const [search, setSearch] = useState('');
  const [filterPnr, setFilterPnr] = useState('');
  const [filterTarget, setFilterTarget] = useState('');
  const [filterSuccess, setFilterSuccess] = useState('');
  const [currentPage, setCurrentPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [itemsPerPage] = useState(20);
  const [testMsg, setTestMsg] = useState(null);
  const [testing, setTesting] = useState(false);
  const [retryPnr, setRetryPnr] = useState(null);
  const { showToast } = useToast();

  useEffect(() => { loadStatus(); }, []);
  useEffect(() => { loadLogs(); }, [currentPage]); // eslint-disable-line react-hooks/exhaustive-deps

  const loadStatus = async () => {
    try {
      const response = await OdooSyncService.getStatus();
      if (response.success) setStatus(response.data);
    } catch (error) {
      console.error('Error loading odoo status:', error);
    }
  };

  const loadLogs = async (page = currentPage) => {
    setLoading(true);
    try {
      const params = {
        page,
        size: itemsPerPage,
        pnr: filterPnr || undefined,
        target: filterTarget || undefined,
        success: filterSuccess === '' ? undefined : filterSuccess === 'true',
        search: search || undefined
      };
      const response = await OdooSyncService.getLogs(params);
      if (response.success) {
        setLogs(response.data.content || []);
        setTotalPages(response.data.totalPages || 0);
        setTotalElements(response.data.totalElements || 0);
      } else {
        showToast(response.message || 'Không thể tải lịch sử Odoo', 'error');
      }
    } catch (error) {
      console.error('Error loading odoo logs:', error);
      showToast('Có lỗi xảy ra khi tải lịch sử Odoo', 'error');
    } finally {
      setLoading(false);
    }
  };

  const handleSearch = () => {
    setCurrentPage(0);
    loadLogs(0);
  };

  const handleTest = async () => {
    setTesting(true);
    setTestMsg(null);
    try {
      const response = await OdooSyncService.test();
      if (response.success) {
        const d = response.data || {};
        setTestMsg(d.ok ? `Kết nối Odoo OK · HTTP ${d.httpStatus} · ${d.durationMs}ms` : `Kiểm tra thất bại: ${d.error || 'lỗi không xác định'}`);
        loadStatus();
        loadLogs();
      } else {
        setTestMsg(response.message || 'Kiểm tra thất bại');
      }
    } catch (error) {
      console.error('Error testing odoo:', error);
      setTestMsg('Không gọi được API kiểm tra');
    } finally {
      setTesting(false);
    }
  };

  const handleRetry = async () => {
    if (!retryPnr) return;
    try {
      const response = await OdooSyncService.retry(retryPnr);
      if (response.success && response.data && response.data.ok) {
        showToast('Đẩy lại đơn thành công', 'success');
      } else {
        showToast((response.data && response.data.error) || response.message || 'Đẩy lại thất bại', 'error');
      }
      setRetryPnr(null);
      loadStatus();
      loadLogs();
    } catch (error) {
      console.error('Error retry odoo:', error);
      showToast('Có lỗi xảy ra khi đẩy lại', 'error');
    }
  };

  const cfg = status ? status.configured : null;

  return (
    <div className="p-4 md:p-6">
      <Toast />
      <Card title="Đồng bộ Odoo">
        {cfg && !cfg.webhookSecretSet && (
          <div className="mb-4 p-3 rounded-lg bg-yellow-50 border border-yellow-300 text-yellow-800 text-sm">
            Chưa cấu hình ODOO_WEBHOOK_SECRET — webhook legacy đang bị bỏ qua (fail-closed). Kênh trực tiếp vẫn hoạt động nếu đã cấu hình ODOO_CHANNEL_KEY.
          </div>
        )}
        <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-4 gap-3 mb-4">
          <div className="p-4 rounded-lg border border-slate-200 bg-slate-50">
            <div className="text-xs font-bold uppercase text-slate-500 flex items-center gap-1"><FaPlug /> Kênh legacy :8090</div>
            <div className="mt-1 font-semibold">{cfg ? (cfg.webhookSecretSet ? 'Đã cấu hình' : 'Chưa cấu hình secret') : '…'}</div>
            <div className="text-xs text-slate-500 truncate">{cfg ? cfg.connectorUrl : ''}</div>
          </div>
          <div className="p-4 rounded-lg border border-slate-200 bg-slate-50">
            <div className="text-xs font-bold uppercase text-slate-500 flex items-center gap-1"><FaPlug /> Kênh trực tiếp :8069</div>
            <div className="mt-1 font-semibold">{cfg ? (cfg.channelKeySet ? 'Đã cấu hình' : 'Chưa cấu hình key') : '…'}</div>
            <div className="text-xs text-slate-500 truncate">{cfg ? `${cfg.directUrl} · ${cfg.channelCode}` : ''}</div>
          </div>
          <div className="p-4 rounded-lg border border-slate-200 bg-slate-50">
            <div className="text-xs font-bold uppercase text-slate-500 flex items-center gap-1"><FaCheckCircle /> Thành công 7 ngày</div>
            <div className="mt-1 text-2xl font-bold">{status ? status.success7d : '…'}</div>
            <div className="text-xs text-slate-500">Thất bại: {status ? status.failed7d : '…'}</div>
          </div>
          <div className="p-4 rounded-lg border border-slate-200 bg-slate-50">
            <div className="text-xs font-bold uppercase text-slate-500 flex items-center gap-1"><FaClock /> Lần đẩy gần nhất</div>
            <div className="mt-1 font-semibold font-mono">{status && status.lastPush ? status.lastPush.pnr : '—'}</div>
            <div className="text-xs text-slate-500">{status && status.lastPush ? targetLabel(status.lastPush.target) : 'Chưa có lần đẩy nào'}</div>
          </div>
        </div>
        <div className="flex flex-wrap items-center gap-2 mb-4">
          <button onClick={handleTest} disabled={testing} className="px-4 py-2 bg-blue-600 text-white rounded-lg hover:bg-blue-700 font-semibold flex items-center gap-2 disabled:opacity-50">
            <FaSyncAlt className={testing ? 'animate-spin' : ''} /> {testing ? 'Đang kiểm tra…' : 'Kiểm tra kết nối'}
          </button>
          {testMsg && <span className="text-sm font-semibold text-slate-700">{testMsg}</span>}
        </div>
      </Card>

      <Card title={`Lịch sử đẩy (${totalElements})`}>
        <div className="flex flex-wrap items-center gap-2 mb-4">
          <div className="flex items-center gap-2 border border-slate-300 rounded-lg px-3 py-2 bg-white">
            <FaSearch className="text-slate-400" />
            <input value={search} onChange={(e) => setSearch(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && handleSearch()} placeholder="Tìm PNR, lỗi..." className="outline-none text-sm w-48" />
          </div>
          <input value={filterPnr} onChange={(e) => setFilterPnr(e.target.value)} placeholder="PNR" className="border border-slate-300 rounded-lg px-3 py-2 text-sm w-32" />
          <select value={filterTarget} onChange={(e) => setFilterTarget(e.target.value)} className="border border-slate-300 rounded-lg px-3 py-2 text-sm">
            <option value="">Tất cả kênh</option>
            <option value="connector">Legacy :8090</option>
            <option value="direct">Trực tiếp :8069</option>
            <option value="test">Kiểm tra</option>
            <option value="retry">Đẩy lại</option>
          </select>
          <select value={filterSuccess} onChange={(e) => setFilterSuccess(e.target.value)} className="border border-slate-300 rounded-lg px-3 py-2 text-sm">
            <option value="">Mọi trạng thái</option>
            <option value="true">Thành công</option>
            <option value="false">Thất bại</option>
          </select>
          <button onClick={handleSearch} className="px-4 py-2 bg-slate-800 text-white rounded-lg hover:bg-slate-900 font-semibold text-sm">Lọc</button>
        </div>

        <ResponsiveTable>
          <table>
            <thead>
              <tr>
                <th className="text-left px-4 py-3">PNR</th>
                <th className="text-left px-4 py-3">Kênh</th>
                <th className="text-left px-4 py-3">HTTP</th>
                <th className="text-left px-4 py-3">Trạng thái</th>
                <th className="text-left px-4 py-3">Lỗi</th>
                <th className="text-left px-4 py-3">Lúc</th>
                <th className="text-left px-4 py-3"></th>
              </tr>
            </thead>
            <tbody>
              {logs.map((l) => (
                <tr key={l.maLog} className="border-t border-slate-100 hover:bg-slate-50">
                  <td className="px-4 py-3 font-mono font-semibold">{l.pnr || '—'}</td>
                  <td className="px-4 py-3 text-sm">{targetLabel(l.target)}</td>
                  <td className="px-4 py-3 font-mono text-sm">{l.httpStatus ?? '—'}</td>
                  <td className="px-4 py-3"><StatusBadge success={l.success} /></td>
                  <td className="px-4 py-3 text-sm text-slate-500 max-w-[260px] truncate" title={l.message || l.errorCode || ''}>{l.message || l.errorCode || '—'}</td>
                  <td className="px-4 py-3 text-sm text-slate-500">{l.ngayTao ? new Date(l.ngayTao).toLocaleString('vi-VN') : '—'}</td>
                  <td className="px-4 py-3 text-right">
                    {!l.success && l.pnr && (
                      <button onClick={() => setRetryPnr(l.pnr)} className="text-blue-600 hover:underline text-sm font-semibold flex items-center gap-1 inline-flex"><FaRedo /> Đẩy lại</button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </ResponsiveTable>
        {loading && <div className="py-4 text-center text-slate-500 text-sm">Đang tải…</div>}
        <div className="flex items-center justify-between mt-3 text-sm text-slate-500">
          <span>Trang {currentPage + 1}/{Math.max(totalPages, 1)} · {totalElements} dòng</span>
          <div className="flex gap-2">
            <button disabled={currentPage <= 0} onClick={() => setCurrentPage((p) => Math.max(0, p - 1))} className="px-3 py-1 border border-slate-300 rounded disabled:opacity-40">‹</button>
            <button disabled={currentPage + 1 >= totalPages} onClick={() => setCurrentPage((p) => p + 1)} className="px-3 py-1 border border-slate-300 rounded disabled:opacity-40">›</button>
          </div>
        </div>
      </Card>

      <ConfirmDialog
        isVisible={retryPnr != null}
        title={`Đẩy lại ${retryPnr || ''}?`}
        message="Đơn sẽ được đẩy lại sang Odoo master và ghi thêm một dòng retry. Hành động này không thể hoàn tác."
        type="warning"
        confirmText="Đẩy lại"
        onConfirm={handleRetry}
        onCancel={() => setRetryPnr(null)}
      />
    </div>
  );
};

export default QuanLyOdooSync;
