import { setupWorker } from 'msw/browser';
import { handlers } from '@aerotally/api-client/mocks';

export const worker = setupWorker(...handlers);
