(() => {
	'use strict';

	const ACTIVITY_URL = '/claims/game/activity';
	const CLAIM_URL = '/claims/game';
	const PROGRESS_URL = '/claims/game/status';
	const STOP_URL = '/claims/game/stop';
	const ROUND_SECONDS = 12;
	const chartValues = [60];

	let gameMode = null;
	let roundTimer = null;
	let roundTimeout = null;
	let roundSeconds = ROUND_SECONDS;
	let currentPrice = 100;
	let basePrice = 100;
	let nextPrice = 100;
	let progress = null;
	let roundLocked = true;
	let requestPending = false;
	let pendingActivity = null;

	const elements = {};

	function csrfHeaders() {
		const token = document.querySelector('meta[name="_csrf"]');
		const header = document.querySelector('meta[name="_csrf_header"]');
		if (!token || !header) {
			throw new Error('CSRF token metadata is missing.');
		}
		return { [header.content]: token.content };
	}

	async function postForm(url, values) {
		const response = await fetch(url, {
			method: 'POST',
			headers: csrfHeaders(),
			body: new URLSearchParams(values)
		});
		if (!response.ok) {
			throw new Error(`Request failed with status ${response.status}`);
		}
		return response.status === 204 ? null : response.json();
	}

	function formatDuration(seconds) {
		const minutes = Math.floor(seconds / 60);
		const remainingSeconds = seconds % 60;
		return `${minutes}m ${String(remainingSeconds).padStart(2, '0')}s`;
	}

	function renderProgress(value) {
		progress = value;
		const activeSeconds = Math.max(0, Math.min(value.activeSeconds, value.requiredSeconds));
		const percent = Math.floor(activeSeconds * 100 / value.requiredSeconds);
		elements.progressBar.style.width = `${percent}%`;
		elements.progressBar.setAttribute('aria-valuenow', String(percent));
		elements.claimButton.disabled = !value.claimReady;
		elements.progressText.textContent = value.claimReady
			? 'Reward ready: claim your 50 points.'
			: `${formatDuration(activeSeconds)} of 60m active play completed.`;
		renderModeButtons();
	}

	function renderModeButtons() {
		document.querySelectorAll('.game-mode-button').forEach(button => {
			const isActiveMode = gameMode === button.dataset.gameMode;
			button.disabled = Boolean(progress && progress.claimReady)
				|| gameMode !== null;
			button.classList.toggle('is-active', isActiveMode);
			button.setAttribute('aria-pressed', String(isActiveMode));
		});
	}

	async function syncProgress() {
		const response = await fetch(PROGRESS_URL);
		if (!response.ok) {
			throw new Error(`Could not load active play progress (${response.status}).`);
		}
		const value = await response.json();
		renderProgress(value);
		if (value.claimReady && gameMode) {
			await stopMarket(false);
		}
	}

	function updateChart() {
		chartValues.push(60 - (currentPrice - basePrice) * 8);
		if (chartValues.length > 18) {
			chartValues.shift();
		}
		const points = chartValues.map((value, index) => {
			const x = index * 640 / Math.max(chartValues.length - 1, 1);
			const y = Math.max(8, Math.min(112, value));
			return `${x},${y}`;
		});
		elements.chartLine.setAttribute('points', points.join(' '));
		elements.marketPrice.textContent = currentPrice.toFixed(2);
	}

	function setPredictionButtonsDisabled(disabled) {
		document.querySelectorAll('.market-prediction').forEach(button => {
			button.disabled = disabled;
		});
	}

	function finishRound(direction) {
		if (roundLocked || !gameMode) {
			return;
		}
		roundLocked = true;
		setPredictionButtonsDisabled(true);
		clearInterval(roundTimer);
		roundTimer = null;

		if (!direction) {
			currentPrice = nextPrice;
			updateChart();
			elements.roundPrompt.textContent = 'Round missed. Make a prediction next time to keep your active play going.';
			scheduleNextRound();
			return;
		}

		requestPending = true;
		elements.roundPrompt.textContent = 'Recording your prediction...';
		const activity = postForm(ACTIVITY_URL, { gameMode, direction })
			.then(value => {
				renderProgress(value);
				if (value.claimReady) {
					elements.roundPrompt.textContent = 'Your reward is ready. Claim 50 points to continue playing.';
					deactivateMarketUi();
					return;
				}
				const wentUp = nextPrice > currentPrice;
				const wasCorrect = (direction === 'up') === wentUp;
				currentPrice = nextPrice;
				updateChart();
				elements.roundPrompt.textContent = wasCorrect
					? 'Good call! The simulated market moved in your predicted direction.'
					: 'Not this time. The simulated market moved the other way.';
			})
			.catch(error => {
				console.error('Could not record market game action:', error);
				elements.roundPrompt.textContent = 'Your action could not be recorded. Check your connection and try the next round.';
			})
			.finally(() => {
				requestPending = false;
				if (pendingActivity === activity) {
					pendingActivity = null;
				}
				scheduleNextRound();
			});
		pendingActivity = activity;
	}

	function scheduleNextRound() {
		clearTimeout(roundTimeout);
		if (!gameMode) {
			return;
		}
		roundTimeout = setTimeout(openRound, 1600);
	}

	function openRound() {
		if (!gameMode || requestPending) {
			return;
		}
		roundSeconds = ROUND_SECONDS;
		roundLocked = false;
		nextPrice = Math.max(1, currentPrice + (Math.random() < 0.5 ? -1 : 1) * (0.25 + Math.random() * 1.75));
		elements.roundCountdown.textContent = `${roundSeconds}s`;
		elements.roundPrompt.textContent = 'Predict the direction of the next simulated price move.';
		setPredictionButtonsDisabled(false);
		clearInterval(roundTimer);
		roundTimer = setInterval(() => {
			roundSeconds -= 1;
			elements.roundCountdown.textContent = `${roundSeconds}s`;
			if (roundSeconds <= 0) {
				finishRound(null);
			}
		}, 1000);
	}

	async function stopMarket(showError = true) {
		const wasPlaying = gameMode !== null;
		deactivateMarketUi();
		if (!wasPlaying) {
			return;
		}
		try {
			if (pendingActivity) {
				await pendingActivity;
			}
			await postForm(STOP_URL, {});
		} catch (error) {
			console.error('Could not stop market game activity:', error);
			if (showError) {
				elements.claimMessage.textContent = 'Could not pause the game on the server. Please retry.';
				elements.claimMessage.className = 'ml-2 small text-danger';
			}
		}
	}

	function deactivateMarketUi() {
		gameMode = null;
		clearInterval(roundTimer);
		clearTimeout(roundTimeout);
		roundTimer = null;
		roundTimeout = null;
		roundLocked = true;
		setPredictionButtonsDisabled(true);
		elements.marketGame.hidden = true;
		renderModeButtons();
	}

	async function startMarket(mode, button) {
		if (progress && progress.claimReady) {
			return;
		}
		if (gameMode) {
			await stopMarket();
		}
		gameMode = mode;
		elements.marketGame.hidden = false;
		elements.marketLabel.textContent = mode === 'stocks' ? 'Simulated stock market' : 'Simulated crypto market';
		elements.marketAsset.textContent = mode === 'stocks' ? 'Market index' : 'Crypto index';
		currentPrice = mode === 'stocks' ? 100 : 64000;
		basePrice = currentPrice;
		chartValues.splice(0, chartValues.length, 60);
		updateChart();
		document.querySelectorAll('.game-mode-button').forEach(item => {
			item.classList.toggle('is-active', item === button);
			item.setAttribute('aria-pressed', String(item === button));
		});
		renderModeButtons();
		elements.claimMessage.textContent = '';
		openRound();
	}

	async function claimReward() {
		elements.claimButton.disabled = true;
		elements.claimMessage.textContent = '';
		try {
			await stopMarket(false);
			const response = await fetch(CLAIM_URL, {
				method: 'POST',
				headers: csrfHeaders()
			});
			if (!response.ok) {
				throw new Error(`Claim failed with status ${response.status}.`);
			}
			const stats = await response.json();
			[['monthlyPoints', stats.monthlyPoints], ['annualPoints', stats.annualPoints],
				['numberOfClaims', stats.numberOfClaims]].forEach(([id, value]) => {
				const element = document.getElementById(id);
				if (element) {
					element.textContent = String(value);
				}
			});
			elements.claimMessage.textContent = '50 points added to your balance.';
			elements.claimMessage.className = 'ml-2 small text-success';
			await syncProgress();
		} catch (error) {
			console.error('Could not claim market game reward:', error);
			elements.claimMessage.textContent = 'Could not claim the reward. Please try again.';
			elements.claimMessage.className = 'ml-2 small text-danger';
			try {
				await syncProgress();
			} catch (syncError) {
				console.error('Could not refresh market game progress:', syncError);
			}
		}
	}

	function initialize() {
		elements.progressText = document.getElementById('gameProgressText');
		elements.progressBar = document.getElementById('gameProgressBar');
		elements.claimButton = document.getElementById('gameClaimButton');
		elements.claimMessage = document.getElementById('gameClaimMessage');
		elements.marketGame = document.getElementById('marketGame');
		elements.marketLabel = document.getElementById('marketLabel');
		elements.marketAsset = document.getElementById('marketAsset');
		elements.marketPrice = document.getElementById('marketPrice');
		elements.chartLine = document.getElementById('marketChartLine');
		elements.roundCountdown = document.getElementById('roundCountdown');
		elements.roundPrompt = document.getElementById('roundPrompt');

		document.querySelectorAll('.game-mode-button').forEach(button => {
			button.addEventListener('click', () => startMarket(button.dataset.gameMode, button));
		});
		document.querySelectorAll('.market-prediction').forEach(button => {
			button.addEventListener('click', () => finishRound(button.dataset.direction));
		});
		elements.claimButton.addEventListener('click', claimReward);
		document.getElementById('gamePauseButton').addEventListener('click', () => stopMarket());

		document.addEventListener('visibilitychange', () => {
			if (document.hidden) {
				stopMarket();
			}
		});
		window.addEventListener('pagehide', () => {
			if (gameMode) {
				const stop = () => fetch(STOP_URL, {
					method: 'POST',
					headers: csrfHeaders(),
					body: new URLSearchParams(),
					keepalive: true
				}).then(response => {
					if (!response.ok) {
						throw new Error(`Stop request failed with status ${response.status}`);
					}
				});
				(pendingActivity ? pendingActivity.then(stop) : stop())
					.catch(error => console.error('Could not stop market game on page exit:', error));
			}
		});

		syncProgress().catch(error => {
			console.error('Could not load market game progress:', error);
			elements.progressText.textContent = 'Progress unavailable. Refresh to try again.';
		});
	}

	document.addEventListener('DOMContentLoaded', initialize);
})();
