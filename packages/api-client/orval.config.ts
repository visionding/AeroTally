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
});
