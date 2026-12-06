(() => {
	'use strict';

	const ACTIVITY_URL = '/claims/game/activity';
	const CLAIM_URL = '/claims/game';
	const PROGRESS_URL = '/claims/game/status';
	const STOP_URL = '/claims/game/stop';
	const ROUND_SECONDS = 12;
	const RUNNER_WIDTH = 960;
	const RUNNER_HEIGHT = 360;
	const RUNNER_GROUND = 300;
	const chartValues = [60];
	const LEGACY_GAMES = {
		'bubble-bubble': {
			title: 'Bubble Bubble',
			url: 'https://cdn.htmlgames.com/BubbleBubble/index.html?bgcolor=white'
		},
		'soldier-attack-3': {
			title: 'Soldier Attack 3',
			url: 'https://cdn.htmlgames.com/SoldierAttack3/index.html?bgcolor=white'
		},
		'neon-math': {
			title: 'Neon Math',
			url: 'https://cdn.htmlgames.com/NeonMath/index.html?bgcolor=white'
		},
		'galaxy-shooter': {
			title: 'Galaxy Shooter',
			url: 'https://cdn.htmlgames.com/GalaxyShooter/index.html?bgcolor=white'
		}
	};

	let gameMode = null;
	let activeLegacyGame = null;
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
	let gameTransitioning = false;
	let runnerFrame = null;
	let runnerState = null;
	let lastRunnerActivityAt = 0;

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
			button.disabled = gameTransitioning || Boolean(progress && progress.claimReady)
				|| gameMode !== null;
			button.classList.toggle('is-active', isActiveMode);
			button.setAttribute('aria-pressed', String(isActiveMode));
		});
	}

	function renderArcadeButtons() {
		document.querySelectorAll('.arcade-game-button').forEach(button => {
			button.disabled = gameTransitioning;
			button.classList.toggle('is-active', activeLegacyGame === button.dataset.legacyGame);
			button.setAttribute('aria-pressed', String(activeLegacyGame === button.dataset.legacyGame));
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
			await stopActiveGame(false);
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
					deactivateActiveGameUi();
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

	function resizeRunnerCanvas() {
		const canvas = elements.runnerCanvas;
		const context = elements.runnerContext;
		const rect = canvas.getBoundingClientRect();
		if (!rect.width || !rect.height) {
			return;
		}
		const pixelRatio = Math.min(window.devicePixelRatio || 1, 2);
		canvas.width = Math.round(rect.width * pixelRatio);
		canvas.height = Math.round(rect.height * pixelRatio);
		context.setTransform(
			canvas.width / RUNNER_WIDTH, 0,
			0, canvas.height / RUNNER_HEIGHT, 0, 0
		);
	}

	function createRunnerState() {
		return {
			elapsed: 0,
			distance: 0,
			coins: 0,
			speed: 270,
			nextObstacle: 1.4,
			nextCoins: 0.8,
			objects: [],
			gameOver: false,
			backgroundOffset: 0,
			scoreRefreshAt: 0,
			player: {
				x: 145,
				y: RUNNER_GROUND - 52,
				velocityY: 0,
				onGround: true,
				slideUntil: 0
			}
		};
	}

	function runnerPlayerBounds() {
		const player = runnerState.player;
		const sliding = player.onGround && player.slideUntil > runnerState.elapsed;
		const height = sliding ? 28 : 52;
		return {
			x: player.x + 5,
			y: player.onGround ? RUNNER_GROUND - height : player.y,
			width: sliding ? 54 : 38,
			height
		};
	}

	function overlaps(first, second) {
		return first.x < second.x + second.width
			&& first.x + first.width > second.x
			&& first.y < second.y + second.height
			&& first.y + first.height > second.y;
	}

	function updateRunner(delta) {
		const state = runnerState;
		const player = state.player;
		state.elapsed += delta;
		state.speed = Math.min(440, 270 + state.elapsed * 2);
		state.distance += state.speed * delta / 50;
		state.backgroundOffset = (state.backgroundOffset + state.speed * delta * 0.2) % RUNNER_WIDTH;

		if (player.onGround) {
			if (player.slideUntil <= state.elapsed) {
				player.y = RUNNER_GROUND - 52;
			}
		} else {
			player.y += player.velocityY * delta;
			player.velocityY += 1650 * delta;
			if (player.y >= RUNNER_GROUND - 52) {
				player.y = RUNNER_GROUND - 52;
				player.velocityY = 0;
				player.onGround = true;
			}
		}

		state.nextObstacle -= delta;
		if (state.nextObstacle <= 0) {
			const branch = Math.random() < 0.38;
			state.objects.push({
				kind: 'obstacle',
				type: branch ? 'branch' : 'crate',
				x: RUNNER_WIDTH + 20,
				y: branch ? 237 : 262,
				width: branch ? 74 : 42,
				height: branch ? 21 : 38
			});
			state.nextObstacle = Math.max(1.05, 1.55 + Math.random() * 0.9 - state.elapsed * 0.004);
		}

		state.nextCoins -= delta;
		if (state.nextCoins <= 0) {
			for (let index = 0; index < 5; index++) {
				state.objects.push({
					kind: 'coin',
					x: RUNNER_WIDTH + index * 36,
					y: 207 + Math.sin(index * 0.8) * 28,
					width: 22,
					height: 22
				});
			}
			state.nextCoins = 1.2 + Math.random() * 0.7;
		}

		const bounds = runnerPlayerBounds();
		state.objects = state.objects.filter(object => {
			object.x -= state.speed * delta;
			if (object.kind === 'coin') {
				const coinBounds = { x: object.x - 3, y: object.y - 3, width: 28, height: 28 };
				if (overlaps(bounds, coinBounds)) {
					state.coins += 1;
					elements.runnerCoinScore.textContent = String(state.coins);
					return false;
				}
				return object.x > -30;
			}
			if (overlaps(bounds, object)) {
				state.gameOver = true;
				elements.runnerMessage.textContent =
					`Run over! You collected ${state.coins} coins. Press jump or tap Jump to run again.`;
				return true;
			}
			return object.x + object.width > -10;
		});

		if (state.elapsed >= state.scoreRefreshAt) {
			elements.runnerDistance.textContent = `${Math.floor(state.distance)} m`;
			state.scoreRefreshAt = state.elapsed + 0.25;
		}
	}

	function drawRunner() {
		const context = elements.runnerContext;
		const state = runnerState;
		if (!context || !state) {
			return;
		}

		const sky = context.createLinearGradient(0, 0, 0, RUNNER_HEIGHT);
		sky.addColorStop(0, '#9de3ff');
		sky.addColorStop(1, '#f4fcff');
		context.fillStyle = sky;
		context.fillRect(0, 0, RUNNER_WIDTH, RUNNER_HEIGHT);

		context.fillStyle = 'rgba(255, 255, 255, 0.82)';
		[130, 410, 720].forEach((baseX, index) => {
			const x = (baseX - state.backgroundOffset * (0.25 + index * 0.08) + RUNNER_WIDTH * 2)
				% (RUNNER_WIDTH + 160) - 80;
			context.beginPath();
			context.arc(x, 78 + index * 16, 22, 0, Math.PI * 2);
			context.arc(x + 24, 70 + index * 16, 30, 0, Math.PI * 2);
			context.arc(x + 54, 82 + index * 16, 20, 0, Math.PI * 2);
			context.fill();
		});

		context.fillStyle = '#9bd7a6';
		context.beginPath();
		context.moveTo(0, RUNNER_GROUND);
		context.quadraticCurveTo(170, 212, 360, RUNNER_GROUND);
		context.quadraticCurveTo(610, 205, RUNNER_WIDTH, RUNNER_GROUND);
		context.closePath();
		context.fill();
		context.fillStyle = '#62bd75';
		context.fillRect(0, RUNNER_GROUND, RUNNER_WIDTH, RUNNER_HEIGHT - RUNNER_GROUND);
		context.fillStyle = 'rgba(255, 255, 255, 0.48)';
		for (let x = -(state.backgroundOffset % 70); x < RUNNER_WIDTH; x += 70) {
			context.fillRect(x, RUNNER_GROUND + 27, 34, 4);
		}

		state.objects.forEach(object => {
			if (object.kind === 'coin') {
				context.fillStyle = '#f6b91a';
				context.beginPath();
				context.arc(object.x + 11, object.y + 11, 11, 0, Math.PI * 2);
				context.fill();
				context.strokeStyle = '#fff1a8';
				context.lineWidth = 3;
				context.beginPath();
				context.arc(object.x + 11, object.y + 11, 6, 0, Math.PI * 2);
				context.stroke();
			} else if (object.type === 'branch') {
				context.fillStyle = '#754c24';
				context.fillRect(object.x, object.y, object.width, object.height);
				context.fillStyle = '#4f8d4c';
				context.fillRect(object.x + 13, object.y - 8, 24, 10);
				context.fillRect(object.x + 49, object.y - 8, 16, 10);
			} else {
				context.fillStyle = '#d87946';
				context.fillRect(object.x, object.y, object.width, object.height);
				context.strokeStyle = '#9d4e30';
				context.lineWidth = 3;
				context.strokeRect(object.x + 5, object.y + 5, object.width - 10, object.height - 10);
				context.beginPath();
				context.moveTo(object.x + 7, object.y + 7);
				context.lineTo(object.x + object.width - 7, object.y + object.height - 7);
				context.moveTo(object.x + object.width - 7, object.y + 7);
				context.lineTo(object.x + 7, object.y + object.height - 7);
				context.stroke();
			}
		});

		const bounds = runnerPlayerBounds();
		const player = state.player;
		const sliding = player.onGround && player.slideUntil > state.elapsed;
		const stride = Math.sin(state.elapsed * 18) * 7;
		context.fillStyle = 'rgba(39, 67, 87, 0.18)';
		context.beginPath();
		context.ellipse(player.x + 24, RUNNER_GROUND + 3, 29, 6, 0, 0, Math.PI * 2);
		context.fill();

		if (sliding) {
			context.fillStyle = '#2468a2';
			context.fillRect(bounds.x + 2, bounds.y + 6, 44, 18);
			context.fillStyle = '#f1b18a';
			context.beginPath();
			context.arc(bounds.x + 44, bounds.y + 8, 11, 0, Math.PI * 2);
			context.fill();
			context.fillStyle = '#ef7355';
			context.fillRect(bounds.x - 8, bounds.y + 5, 16, 5);
		} else {
			const headY = bounds.y + 12;
			context.fillStyle = '#ef7355';
			context.beginPath();
			context.moveTo(player.x + 8, bounds.y + 25);
			context.lineTo(player.x - 10, bounds.y + 19);
			context.lineTo(player.x + 8, bounds.y + 17);
			context.fill();
			context.fillStyle = '#f1b18a';
			context.beginPath();
			context.arc(player.x + 23, headY, 12, 0, Math.PI * 2);
			context.fill();
			context.fillStyle = '#263d55';
			context.fillRect(player.x + 12, bounds.y + 24, 23, 25);
			context.fillStyle = '#f6c344';
			context.fillRect(player.x + 22, bounds.y + 26, 6, 20);
			context.strokeStyle = '#263d55';
			context.lineWidth = 6;
			context.lineCap = 'round';
			context.beginPath();
			context.moveTo(player.x + 18, bounds.y + 47);
			context.lineTo(player.x + 13 + stride, bounds.y + 59);
			context.moveTo(player.x + 30, bounds.y + 47);
			context.lineTo(player.x + 35 - stride, bounds.y + 59);
			context.stroke();
		}

		if (state.gameOver) {
			context.fillStyle = 'rgba(20, 37, 53, 0.46)';
			context.fillRect(0, 0, RUNNER_WIDTH, RUNNER_HEIGHT);
			context.fillStyle = '#fff';
			context.textAlign = 'center';
			context.font = 'bold 34px sans-serif';
			context.fillText('Run over!', RUNNER_WIDTH / 2, 158);
			context.font = '20px sans-serif';
			context.fillText('Jump to try again', RUNNER_WIDTH / 2, 194);
		}
	}

	function animateRunner(timestamp) {
		if (gameMode !== 'runner' || !runnerState) {
			runnerFrame = null;
			return;
		}
		if (runnerState.gameOver) {
			drawRunner();
			runnerFrame = null;
			return;
		}
		const delta = Math.min(Math.max((timestamp - runnerState.lastFrame) / 1000, 0), 0.04);
		runnerState.lastFrame = timestamp;
		updateRunner(delta);
		drawRunner();
		runnerFrame = window.requestAnimationFrame(animateRunner);
	}

	function resetRunner() {
		runnerState = createRunnerState();
		runnerState.lastFrame = performance.now();
		elements.runnerCoinScore.textContent = '0';
		elements.runnerDistance.textContent = '0 m';
		elements.runnerMessage.textContent =
			'Use the arrow keys or buttons to dodge obstacles and collect coins.';
		resizeRunnerCanvas();
		drawRunner();
		if (runnerFrame === null) {
			runnerFrame = window.requestAnimationFrame(animateRunner);
		}
	}

	function recordRunnerActivity(direction) {
		const now = Date.now();
		if (gameMode !== 'runner' || pendingActivity || now - lastRunnerActivityAt < 5200) {
			return;
		}
		lastRunnerActivityAt = now;
		const activity = postForm(ACTIVITY_URL, { gameMode: 'runner', direction })
			.then(value => {
				renderProgress(value);
				if (value.claimReady) {
					elements.runnerMessage.textContent = 'Your reward is ready. Claim 50 points to continue.';
					deactivateActiveGameUi();
				}
			})
			.catch(error => {
				console.error('Could not record runner game action:', error);
				elements.runnerMessage.textContent =
					'Your action could not be recorded. Check your connection and keep playing to retry.';
			})
			.finally(() => {
				if (pendingActivity === activity) {
					pendingActivity = null;
				}
			});
		pendingActivity = activity;
	}

	function runnerAction(direction) {
		if (gameMode !== 'runner' || !runnerState) {
			return;
		}
		if (runnerState.gameOver) {
			resetRunner();
		}
		const player = runnerState.player;
		if (direction === 'up' && player.onGround && player.slideUntil <= runnerState.elapsed) {
			player.velocityY = -620;
			player.onGround = false;
		} else if (direction === 'down' && player.onGround) {
			player.slideUntil = runnerState.elapsed + 0.7;
		}
		recordRunnerActivity(direction);
	}

	async function stopActiveGame(showError = true) {
		const wasPlaying = gameMode !== null;
		deactivateActiveGameUi();
		if (!wasPlaying) {
			return true;
		}
		try {
			if (pendingActivity) {
				await pendingActivity;
			}
			await postForm(STOP_URL, {});
			return true;
		} catch (error) {
			console.error('Could not stop active game activity:', error);
			if (showError) {
				elements.claimMessage.textContent = 'Could not pause the game on the server. Please retry.';
				elements.claimMessage.className = 'ml-2 small text-danger';
			}
			return false;
		}
	}

	function deactivateActiveGameUi() {
		gameMode = null;
		clearInterval(roundTimer);
		clearTimeout(roundTimeout);
		roundTimer = null;
		roundTimeout = null;
		roundLocked = true;
		setPredictionButtonsDisabled(true);
		elements.marketGame.hidden = true;
		elements.runnerGame.hidden = true;
		if (runnerFrame !== null) {
			window.cancelAnimationFrame(runnerFrame);
			runnerFrame = null;
		}
		runnerState = null;
		renderModeButtons();
	}

	async function startMarket(mode, button) {
		if (gameTransitioning || (progress && progress.claimReady)) {
			return;
		}
		gameTransitioning = true;
		renderModeButtons();
		renderArcadeButtons();
		try {
			if (gameMode && !await stopActiveGame()) {
				return;
			}
			if (document.hidden) {
				return;
			}
			stopLegacyGame();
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
			elements.claimMessage.textContent = '';
			openRound();
		} finally {
			gameTransitioning = false;
			renderModeButtons();
			renderArcadeButtons();
		}
	}

	async function startRunner(button) {
		if (gameTransitioning || (progress && progress.claimReady)) {
			return;
		}
		gameTransitioning = true;
		renderModeButtons();
		renderArcadeButtons();
		try {
			if (gameMode && !await stopActiveGame()) {
				return;
			}
			if (document.hidden) {
				return;
			}
			stopLegacyGame();
			gameMode = 'runner';
			elements.runnerGame.hidden = false;
			elements.claimMessage.textContent = '';
			lastRunnerActivityAt = 0;
			resetRunner();
			document.querySelectorAll('.game-mode-button').forEach(item => {
				item.classList.toggle('is-active', item === button);
				item.setAttribute('aria-pressed', String(item === button));
			});
		} finally {
			gameTransitioning = false;
			renderModeButtons();
			renderArcadeButtons();
		}
	}

	async function startLegacyGame(gameId) {
		const game = LEGACY_GAMES[gameId];
		if (gameTransitioning || !game || activeLegacyGame === gameId) {
			return;
		}
		gameTransitioning = true;
		renderModeButtons();
		renderArcadeButtons();
		try {
			if (gameMode && !await stopActiveGame()) {
				return;
			}
			if (document.hidden) {
				return;
			}
			stopLegacyGame();
			activeLegacyGame = gameId;
			elements.legacyGameTitle.textContent = game.title;
			elements.legacyGameFrame.title = game.title;
			elements.legacyGameFrame.src = game.url;
			elements.arcadeGamePanel.hidden = false;
		} finally {
			gameTransitioning = false;
			renderModeButtons();
			renderArcadeButtons();
		}
	}

	function startDefaultClassicGame() {
		const startWhenVisible = () => {
			if (document.hidden) {
				return;
			}
			document.removeEventListener('visibilitychange', startWhenVisible);
			startLegacyGame('bubble-bubble').catch(error => {
				console.error('Could not start the first classic game:', error);
				elements.legacyGameTitle.textContent = 'Could not start Bubble Bubble. Select a game to try again.';
				elements.arcadeGamePanel.hidden = false;
			});
		};
		startWhenVisible();
		if (document.hidden) {
			document.addEventListener('visibilitychange', startWhenVisible);
		}
	}

	function stopLegacyGame() {
		activeLegacyGame = null;
		elements.legacyGameFrame.src = 'about:blank';
		elements.arcadeGamePanel.hidden = true;
		renderArcadeButtons();
	}

	async function claimReward() {
		elements.claimButton.disabled = true;
		elements.claimMessage.textContent = '';
		try {
			if (!await stopActiveGame(false)) {
				throw new Error('Could not stop gameplay before claiming.');
			}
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
			console.error('Could not claim game reward:', error);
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
		elements.runnerGame = document.getElementById('runnerGame');
		elements.runnerCanvas = document.getElementById('coinRunnerCanvas');
		elements.runnerContext = elements.runnerCanvas.getContext('2d');
		elements.runnerCoinScore = document.getElementById('runnerCoinScore');
		elements.runnerDistance = document.getElementById('runnerDistance');
		elements.runnerMessage = document.getElementById('runnerMessage');
		elements.marketLabel = document.getElementById('marketLabel');
		elements.marketAsset = document.getElementById('marketAsset');
		elements.marketPrice = document.getElementById('marketPrice');
		elements.chartLine = document.getElementById('marketChartLine');
		elements.roundCountdown = document.getElementById('roundCountdown');
		elements.roundPrompt = document.getElementById('roundPrompt');
		elements.arcadeGamePanel = document.getElementById('arcadeGamePanel');
		elements.legacyGameFrame = document.getElementById('legacyGameFrame');
		elements.legacyGameTitle = document.getElementById('arcadeGameTitle');

		document.querySelectorAll('.game-mode-button').forEach(button => {
			button.addEventListener('click', () => {
				if (button.dataset.gameMode === 'runner') {
					startRunner(button);
				} else {
					startMarket(button.dataset.gameMode, button);
				}
			});
		});
		document.querySelectorAll('.arcade-game-button').forEach(button => {
			button.addEventListener('click', () => startLegacyGame(button.dataset.legacyGame));
		});
		document.querySelectorAll('.market-prediction').forEach(button => {
			button.addEventListener('click', () => finishRound(button.dataset.direction));
		});
		document.getElementById('runnerJumpButton').addEventListener('click', () => runnerAction('up'));
		document.getElementById('runnerSlideButton').addEventListener('click', () => runnerAction('down'));
		elements.claimButton.addEventListener('click', claimReward);
		document.getElementById('gamePauseButton').addEventListener('click', () => stopActiveGame());
		document.getElementById('runnerPauseButton').addEventListener('click', () => stopActiveGame());
		document.getElementById('stopArcadeGame').addEventListener('click', stopLegacyGame);
		renderArcadeButtons();
		startDefaultClassicGame();

		document.addEventListener('keydown', event => {
			if (gameMode !== 'runner' || event.repeat) {
				return;
			}
			if (event.target instanceof HTMLElement
					&& (event.target.isContentEditable
						|| /^(INPUT|TEXTAREA|SELECT)$/.test(event.target.tagName)
						|| event.target.closest('.runner-controls button'))) {
				return;
			}
			if (event.code === 'Space' || event.key === 'ArrowUp') {
				event.preventDefault();
				runnerAction('up');
			} else if (event.key === 'ArrowDown') {
				event.preventDefault();
				runnerAction('down');
			}
		});
		window.addEventListener('resize', () => {
			if (gameMode === 'runner') {
				resizeRunnerCanvas();
			}
		});

		document.addEventListener('visibilitychange', () => {
			if (document.hidden) {
				stopActiveGame();
				stopLegacyGame();
			}
		});
		window.addEventListener('pagehide', () => {
			stopLegacyGame();
			if (gameMode) {
				if (runnerFrame !== null) {
					window.cancelAnimationFrame(runnerFrame);
					runnerFrame = null;
				}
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
