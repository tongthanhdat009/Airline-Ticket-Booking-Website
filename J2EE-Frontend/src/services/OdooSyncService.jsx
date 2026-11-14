import apiClient from './apiClient';

const BASE_URL = '/admin/odoo';

/**
 * Service cho dong bo Odoo (trang thai ket noi + lich su day don)
 */
const OdooSyncService = {
    /**
     * Trang thai ket noi Odoo (2 kenh + dem 7 ngay + lan day cuoi)
     * @returns {Promise} - ApiResponse<Map>
     */
    getStatus: async () => {
        const response = await apiClient.get(`${BASE_URL}/status`);
        return response.data;
    },

    /**
     * Lich su day don Odoo (phan trang server)
     * @param {Object} params - pnr, target, success, search, page, size
     * @returns {Promise} - ApiResponse<Page<OdooSyncLog>>
     */
    getLogs: async (params = {}) => {
        const defaultParams = {
            page: 0,
            size: 20,
            ...params
        };
        const response = await apiClient.get(`${BASE_URL}/logs`, { params: defaultParams });
        return response.data;
    },

    /**
     * Kiem tra ket noi Odoo master (GET catalog limit=1)
     * @returns {Promise} - ApiResponse<Map{ok, httpStatus, durationMs}>
     */
    test: async () => {
        const response = await apiClient.post(`${BASE_URL}/test`);
        return response.data;
    },

    /**
     * Phat lai lan day that bai gan nhat cua PNR
     * @param {string} pnr - PNR don hang
     * @returns {Promise} - ApiResponse<Map{ok, logId}>
     */
    retry: async (pnr) => {
        const response = await apiClient.post(`${BASE_URL}/retry`, null, { params: { pnr } });
        return response.data;
    }
};

export default OdooSyncService;
