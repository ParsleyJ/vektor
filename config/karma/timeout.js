// The same limit as runTest has on every other target. Mocha's own is 2 seconds, too short for property tests.
config.set({
    browserNoActivityTimeout: 90000,
    client: { mocha: { timeout: 60000 } },
});
