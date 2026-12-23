import { defineConfig } from 'orval';

export default defineConfig({
  iam: {
    input: {
      target: '../../contracts/openapi/iam.yaml',
    },
    output: {
      mode: 'tags-split',
      target: './src/generated/iam.ts',
      schemas: './src/generated/model',
      client: 'react-query',
      httpClient: 'axios',
      mock: {
        type: 'msw',
        delay: 250,
        useExamples: true,
      },
      override: {
        mutator: {
          path: './src/http-client.ts',
          name: 'customInstance',
        },
      },
    },
  },
  navdata: {
    input: {
      target: '../../contracts/openapi/navdata.yaml',
    },
    output: {
      mode: 'tags-split',
      target: './src/generated/navdata.ts',
      schemas: './src/generated/navdata-model',
      client: 'react-query',
      httpClient: 'axios',
      mock: {
        type: 'msw',
        delay: 250,
        useExamples: true,
      },
      override: {
        mutator: {
          path: './src/http-client.ts',
          name: 'customInstance',
        },
      },
    },
  },
  aeroInfo: {
    input: {
      target: '../../contracts/openapi/aero-info.yaml',
    },
    output: {
      mode: 'tags-split',
      target: './src/generated/aero-info.ts',
      schemas: './src/generated/aero-info-model',
      client: 'react-query',
      httpClient: 'axios',
      mock: {
        type: 'msw',
        delay: 250,
        useExamples: true,
      },
      override: {
        mutator: {
          path: './src/http-client.ts',
          name: 'customInstance',
        },
      },
    },
  },
  flightplan: {
    input: {
      target: '../../contracts/openapi/flightplan.yaml',
    },
    output: {
      mode: 'tags-split',
      target: './src/generated/flightplan.ts',
      schemas: './src/generated/flightplan-model',
      client: 'react-query',
      httpClient: 'axios',
      mock: {
        type: 'msw',
        delay: 250,
        useExamples: true,
      },
      override: {
        mutator: {
          path: './src/http-client.ts',
          name: 'customInstance',
        },
      },
    },
  },
});
