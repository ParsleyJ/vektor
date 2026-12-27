// The default of 2 seconds is too short for the largest tests in WebAssembly.
config.set({ client: { mocha: { timeout: 10000 } } });
