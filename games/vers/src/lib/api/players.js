// Players tag (specs/api.yml).
import { apiRequest } from './client.js';

export const getMyProgress = () => apiRequest('getMyProgress');
export const getMyWallet = () => apiRequest('getMyWallet');
export const listMyCoinLedgerEntries = ({ page } = {}) => apiRequest('listMyCoinLedgerEntries', { query: { page } });
export const listMyBuffInventories = () => apiRequest('listMyBuffInventories');
export const claimAdReward = () => apiRequest('claimAdReward');
