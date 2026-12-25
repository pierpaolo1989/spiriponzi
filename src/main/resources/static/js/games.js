(() => {
	'use strict';

	const ACTIVITY_URL = '/claims/game/activity';
	const CLAIM_URL = '/claims/game';
	const RUNNER_COIN_URL = '/claims/game/runner-coin';
	const PROGRESS_URL = '/claims/game/status';
	const STOP_URL = '/claims/game/stop';
	const ROUND_SECONDS = 12;
	const RUNNER_WIDTH = 960;
	const RUNNER_HEIGHT = 360;
	const RUNNER_GROUND = 300;
	const RUNNER_STEP = 1 / 60;
	const RUNNER_JUMP_SPEED = 620;
	const RUNNER_DIVE_SPEED = 760;
	const RUNNER_GRAVITY = 1650;
	const RUNNER_DIVE_GRAVITY = 4200;
	const RUNNER_JUMP_BUFFER_SECONDS = 0.15;
	const RUNNER_BREAK_INTERVAL_SECONDS = 60;
	const RUNNER_BREAK_WAIT_SECONDS = 5;
	const RUNNER_RESUME_SECONDS = 1.5;
	const RUNNER_AD_URL = 'https://acceptable.a-ads.com/2462874/?size=Adaptive';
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
	let runnerBackground = null;
	let runnerSprites = {};
	let runnerSlideHeld = false;
	// Kept across runs and pauses so that restarting does not postpone the ad break.
	let runnerPlaySeconds = 0;
	let runnerBreakTimer = null;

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

	function renderUserStats(stats) {
		[['monthlyPoints', stats.monthlyPoints], ['annualPoints', stats.annualPoints],
			['numberOfClaims', stats.numberOfClaims]].forEach(([id, value]) => {
			const element = document.getElementById(id);
			if (element) {
				element.textContent = String(value);
			}
		});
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

	function createCryptoSprite(path, ticker, color) {
		const sprite = document.createElement('canvas');
		sprite.width = 36;
		sprite.height = 36;
		const context = sprite.getContext('2d');
		const image = new Image();
		const drawSprite = () => {
			context.clearRect(0, 0, sprite.width, sprite.height);
			const gradient = context.createLinearGradient(3, 3, 33, 33);
			gradient.addColorStop(0, '#fff3ba');
			gradient.addColorStop(1, color);
			context.fillStyle = gradient;
			context.beginPath();
			context.arc(18, 18, 16, 0, Math.PI * 2);
			context.fill();
			context.strokeStyle = '#fff0a8';
			context.lineWidth = 2;
			context.stroke();
			if (image.complete && image.naturalWidth) {
				context.save();
				context.beginPath();
				context.arc(18, 18, 10, 0, Math.PI * 2);
				context.clip();
				context.drawImage(image, 8, 8, 20, 20);
				context.restore();
			} else {
				context.fillStyle = '#fff';
				context.font = 'bold 9px sans-serif';
				context.textAlign = 'center';
				context.textBaseline = 'middle';
				context.fillText(ticker, 18, 18);
			}
		};
		image.addEventListener('load', drawSprite, { once: true });
		image.src = path;
		drawSprite();
		return sprite;
	}

	function createSpriponziSprite() {
		const sprite = document.createElement('canvas');
		sprite.width = 44;
		sprite.height = 44;
		const context = sprite.getContext('2d');
		const image = new Image();
		const drawSprite = () => {
			context.clearRect(0, 0, sprite.width, sprite.height);
			context.fillStyle = '#ffc857';
			context.shadowColor = '#ff4fd8';
			context.shadowBlur = 12;
			context.beginPath();
			context.arc(22, 22, 20, 0, Math.PI * 2);
			context.fill();
			context.shadowBlur = 0;
			if (image.complete && image.naturalWidth) {
				context.drawImage(image, 4, 4, 36, 36);
			} else {
				context.fillStyle = '#17203d';
				context.font = 'bold 12px sans-serif';
				context.textAlign = 'center';
				context.textBaseline = 'middle';
				context.fillText('SP', 22, 22);
			}
		};
		image.addEventListener('load', drawSprite, { once: true });
		image.src = '/img/spiriponzi-mark.svg';
		drawSprite();
		return sprite;
	}

	function createRunnerBackground() {
		const background = document.createElement('canvas');
		background.width = RUNNER_WIDTH;
		background.height = RUNNER_HEIGHT;
		const context = background.getContext('2d');
		const sky = context.createLinearGradient(0, 0, 0, RUNNER_HEIGHT);
		sky.addColorStop(0, '#090b25');
		sky.addColorStop(0.62, '#211044');
		sky.addColorStop(1, '#38134f');
		context.fillStyle = sky;
		context.fillRect(0, 0, RUNNER_WIDTH, RUNNER_HEIGHT);

		let seed = 316361;
		const random = () => {
			seed = (seed * 16807) % 2147483647;
			return (seed - 1) / 2147483646;
		};
		for (let index = 0; index < 85; index++) {
			const x = random() * RUNNER_WIDTH;
			const y = random() * 185;
			context.fillStyle = index % 4 === 0 ? '#ff73d1' : '#9df8ff';
			context.globalAlpha = 0.3 + random() * 0.7;
			context.fillRect(x, y, index % 5 === 0 ? 2 : 1, index % 5 === 0 ? 2 : 1);
		}
		context.globalAlpha = 1;

		const sun = context.createLinearGradient(0, 74, 0, 224);
		sun.addColorStop(0, '#ff7bce');
		sun.addColorStop(1, '#fc5d7d');
		context.fillStyle = sun;
		context.beginPath();
		context.arc(754, 147, 72, Math.PI, 0);
		context.lineTo(826, 147);
		context.arc(754, 147, 72, 0, Math.PI);
		context.fill();
		context.fillStyle = '#291044';
		for (let y = 158; y < 221; y += 14) {
			context.fillRect(675, y, 158, y < 186 ? 4 : 7);
		}

		const buildingColors = ['#111633', '#171336', '#131b3d'];
		for (let x = -8; x < RUNNER_WIDTH; ) {
			const width = 38 + Math.floor(random() * 48);
			const height = 50 + Math.floor(random() * 90);
			const top = RUNNER_GROUND - height;
			context.fillStyle = buildingColors[Math.floor(random() * buildingColors.length)];
			context.fillRect(x, top, width, height);
			context.fillStyle = random() > 0.5 ? 'rgba(86, 244, 255, 0.72)' : 'rgba(255, 83, 203, 0.72)';
			for (let windowY = top + 10; windowY < RUNNER_GROUND - 8; windowY += 17) {
				for (let windowX = x + 7; windowX < x + width - 5; windowX += 14) {
					if (random() > 0.38) {
						context.fillRect(windowX, windowY, 5, 7);
					}
				}
			}
			context.fillStyle = 'rgba(86, 244, 255, 0.42)';
			context.fillRect(x, top, 2, height);
			x += width + 5;
		}
		context.fillStyle = 'rgba(255, 71, 190, 0.45)';
		context.fillRect(0, RUNNER_GROUND - 1, RUNNER_WIDTH, 2);
		context.fillStyle = 'rgba(88, 245, 255, 0.28)';
		context.fillRect(0, RUNNER_GROUND + 1, RUNNER_WIDTH, 2);
		runnerBackground = background;
	}

	// Glows are rendered once here because shadowBlur on every frame makes the animation stutter.
	function createObstacleSprite(width, height, draw) {
		const padding = 16;
		const scale = 2;
		const sprite = document.createElement('canvas');
		sprite.width = (width + padding * 2) * scale;
		sprite.height = (height + padding * 2) * scale;
		const context = sprite.getContext('2d');
		context.scale(scale, scale);
		context.translate(padding, padding);
		draw(context, width, height, scale);
		return { image: sprite, padding };
	}

	function createCrateSprite() {
		return createObstacleSprite(42, 38, (context, width, height, scale) => {
			context.fillStyle = '#21264a';
			context.shadowColor = '#55f4ff';
			context.shadowBlur = 8 * scale;
			context.fillRect(0, 0, width, height);
			context.shadowBlur = 0;
			context.strokeStyle = '#55f4ff';
			context.lineWidth = 3;
			context.strokeRect(5, 5, width - 10, height - 10);
			context.beginPath();
			context.moveTo(7, 7);
			context.lineTo(width - 7, height - 7);
			context.moveTo(width - 7, 7);
			context.lineTo(7, height - 7);
			context.stroke();
		});
	}

	function createBranchSprite() {
		return createObstacleSprite(74, 21, (context, width, height, scale) => {
			context.fillStyle = '#a243a7';
			context.shadowColor = '#ff4fd8';
			context.shadowBlur = 9 * scale;
			context.fillRect(0, 0, width, height);
			context.shadowBlur = 0;
			context.fillStyle = '#55f4ff';
			context.fillRect(13, -8, 24, 10);
			context.fillRect(49, -8, 16, 10);
		});
	}

	function createRunnerState() {
		return {
			elapsed: 0,
			distance: 0,
			coins: 0,
			spriponziCoins: 0,
			speed: 270,
			nextObstacle: 1.4,
			nextCoins: 0.8,
			accumulator: 0,
			objects: [],
			gameOver: false,
			backgroundOffset: 0,
			scoreRefreshAt: 0,
			onBreak: false,
			resumeIn: 0,
			player: {
				x: 145,
				y: RUNNER_GROUND - 52,
				previousY: RUNNER_GROUND - 52,
				velocityY: 0,
				onGround: true,
				diving: false,
				jumpQueuedAt: -Infinity,
				slideUntil: 0
			}
		};
	}

	function jumpRunner(player) {
		player.velocityY = -RUNNER_JUMP_SPEED;
		player.onGround = false;
		player.jumpQueuedAt = -Infinity;
	}

	function runnerPlayerBounds() {
		const player = runnerState.player;
		const sliding = player.onGround && (runnerSlideHeld || player.slideUntil > runnerState.elapsed);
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
		if (state.gameOver) {
			return;
		}
		const player = state.player;
		state.elapsed += delta;
		runnerPlaySeconds += delta;
		player.previousY = player.y;
		state.speed = Math.min(440, 270 + state.elapsed * 2);
		state.distance += state.speed * delta / 50;
		state.backgroundOffset = (state.backgroundOffset + state.speed * delta) % 86;

		if (player.onGround) {
			if (player.slideUntil <= state.elapsed) {
				player.y = RUNNER_GROUND - 52;
			}
		} else {
			player.y += player.velocityY * delta;
			player.velocityY += (player.diving ? RUNNER_DIVE_GRAVITY : RUNNER_GRAVITY) * delta;
			if (player.y >= RUNNER_GROUND - 52) {
				player.y = RUNNER_GROUND - 52;
				player.velocityY = 0;
				player.onGround = true;
				player.diving = false;
				if (state.elapsed - player.jumpQueuedAt <= RUNNER_JUMP_BUFFER_SECONDS) {
					jumpRunner(player);
				}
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
			const spriponziIndex = Math.random() < 0.07 ? 2 : -1;
			const cryptoTypes = ['btc', 'eth', 'usdt'];
			for (let index = 0; index < 5; index++) {
				const spriponziCoin = index === spriponziIndex;
				state.objects.push({
					kind: spriponziCoin ? 'spriponzi' : 'coin',
					type: cryptoTypes[Math.floor(Math.random() * cryptoTypes.length)],
					x: RUNNER_WIDTH + index * 36,
					y: spriponziCoin ? 165 : 207 + Math.sin(index * 0.8) * 28,
					width: spriponziCoin ? 36 : 28,
					height: spriponziCoin ? 36 : 28
				});
			}
			state.nextCoins = 1.2 + Math.random() * 0.7;
		}

		const bounds = runnerPlayerBounds();
		state.objects = state.objects.filter(object => {
			object.x -= state.speed * delta;
			if (object.kind !== 'obstacle') {
				const coinBounds = {
					x: object.x - 2,
					y: object.y - 2,
					width: object.width + 4,
					height: object.height + 4
				};
				if (overlaps(bounds, coinBounds)) {
					if (object.kind === 'spriponzi') {
						state.spriponziCoins += 1;
						state.coins += 1;
						elements.runnerBrandScore.textContent = String(state.spriponziCoins);
						elements.runnerMessage.textContent = 'Spiriponzi Coin collected. Crediting 1 point...';
						postForm(RUNNER_COIN_URL, {})
							.then(renderUserStats)
							.then(() => {
								elements.runnerMessage.textContent =
									'Spiriponzi Coin collected: 1 point added to your balance.';
							})
							.catch(error => {
								console.error('Could not credit Spiriponzi Coin:', error);
								elements.runnerMessage.textContent =
									'Coin collected for the game score, but its point could not be credited. Keep the runner active and try again with another coin.';
							});
					} else {
						state.coins += 1;
					}
					elements.runnerCoinScore.textContent = String(state.coins);
					return false;
				}
				return object.x + object.width > -30;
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

	function drawCyberpunkGround(context, state) {
		context.fillStyle = '#090b20';
		context.fillRect(0, RUNNER_GROUND, RUNNER_WIDTH, RUNNER_HEIGHT - RUNNER_GROUND);
		context.save();
		context.beginPath();
		context.rect(0, RUNNER_GROUND, RUNNER_WIDTH, RUNNER_HEIGHT - RUNNER_GROUND);
		context.clip();
		context.strokeStyle = 'rgba(72, 232, 255, 0.55)';
		context.lineWidth = 1;
		for (let row = 1; row <= 5; row++) {
			const y = RUNNER_GROUND + row * row * 2.4;
			context.beginPath();
			context.moveTo(0, y);
			context.lineTo(RUNNER_WIDTH, y);
			context.stroke();
		}
		const offset = state.backgroundOffset;
		for (let x = -86 - offset; x <= RUNNER_WIDTH + 86; x += 86) {
			context.beginPath();
			context.moveTo(RUNNER_WIDTH / 2 + (x - RUNNER_WIDTH / 2) * 0.12, RUNNER_GROUND);
			context.lineTo(x, RUNNER_HEIGHT);
			context.stroke();
		}
		context.restore();
		context.fillStyle = 'rgba(255, 75, 211, 0.8)';
		context.fillRect(0, RUNNER_GROUND, RUNNER_WIDTH, 2);
	}

	// alpha is how far the current frame is between the previous and the latest physics step.
	function drawRunner(alpha = 1) {
		const context = elements.runnerContext;
		const state = runnerState;
		if (!context || !state) {
			return;
		}

		if (runnerBackground) {
			context.drawImage(runnerBackground, 0, 0);
		}
		const lag = state.gameOver ? 0 : (1 - alpha) * RUNNER_STEP;
		drawCyberpunkGround(context, {
			backgroundOffset: state.backgroundOffset - state.speed * lag
		});
		state.objects.forEach(object => {
			const x = object.x + state.speed * lag;
			if (object.kind === 'obstacle') {
				const { image, padding } = runnerSprites[object.type];
				context.drawImage(image, x - padding, object.y - padding,
					object.width + padding * 2, object.height + padding * 2);
				return;
			}
			if (object.kind === 'spriponzi') {
				context.fillStyle = 'rgba(255, 79, 216, 0.35)';
				context.beginPath();
				context.arc(x + object.width / 2, object.y + object.height / 2,
					object.width / 2 + 4 + Math.sin(state.elapsed * 8) * 2, 0, Math.PI * 2);
				context.fill();
			}
			const sprite = object.kind === 'spriponzi' ? runnerSprites.spriponzi : runnerSprites[object.type];
			context.drawImage(sprite, x, object.y, object.width, object.height);
		});

		const player = state.player;
		const sliding = player.onGround && (runnerSlideHeld || player.slideUntil > state.elapsed);
		const feetY = player.onGround
			? RUNNER_GROUND
			: player.previousY + (player.y - player.previousY) * (state.gameOver ? 1 : alpha) + 52;
		const shadowScale = Math.max(0.45, 1 - (RUNNER_GROUND - feetY) / 220);
		context.fillStyle = 'rgba(0, 0, 0, 0.35)';
		context.beginPath();
		context.ellipse(player.x + 24, RUNNER_GROUND + 3, 27 * shadowScale, 5 * shadowScale, 0, 0, Math.PI * 2);
		context.fill();

		let pose = 'run';
		if (state.gameOver) {
			pose = 'hit';
		} else if (!player.onGround) {
			pose = player.diving ? 'dive' : 'jump';
		} else if (sliding) {
			pose = 'slide';
		}
		window.SpiriponziRunnerCharacter.draw(context, {
			x: player.x + 24,
			feetY,
			pose,
			time: state.elapsed - lag
		});

		if (state.resumeIn > 0) {
			context.fillStyle = '#fff';
			context.textAlign = 'center';
			context.font = 'bold 34px sans-serif';
			context.fillText('Get ready!', RUNNER_WIDTH / 2, 120);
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
		const delta = Math.min(Math.max((timestamp - runnerState.lastFrame) / 1000, 0), 0.1);
		runnerState.lastFrame = timestamp;
		if (runnerState.resumeIn > 0) {
			runnerState.resumeIn -= delta;
		} else {
			runnerState.accumulator += delta;
			while (runnerState.accumulator >= RUNNER_STEP && !runnerState.gameOver) {
				updateRunner(RUNNER_STEP);
				runnerState.accumulator -= RUNNER_STEP;
				if (!runnerState.gameOver && runnerPlaySeconds >= RUNNER_BREAK_INTERVAL_SECONDS) {
					startRunnerBreak();
					return;
				}
			}
			if (runnerSlideHeld && Date.now() - lastRunnerActivityAt >= 5200) {
				recordRunnerActivity('down');
			}
		}
		drawRunner(runnerState.accumulator / RUNNER_STEP);
		runnerFrame = runnerState.gameOver
			? null
			: window.requestAnimationFrame(animateRunner);
	}

	function setRunnerControlsDisabled(disabled) {
		elements.runnerJumpButton.disabled = disabled;
		elements.runnerSlideButton.disabled = disabled;
	}

	function startRunnerBreak() {
		runnerState.onBreak = true;
		runnerFrame = null;
		runnerSlideHeld = false;
		setRunnerControlsDisabled(true);
		elements.runnerCanvas.hidden = true;
		elements.runnerBreak.hidden = false;
		elements.runnerMessage.textContent = 'Ad break: your run is paused.';

		// The advert is created only while visible; no click on it is ever required.
		const advert = document.createElement('iframe');
		advert.title = 'Advertisement';
		advert.dataset.aa = '2462874';
		advert.src = RUNNER_AD_URL;
		elements.runnerBreakAd.replaceChildren(advert);

		let secondsLeft = RUNNER_BREAK_WAIT_SECONDS;
		const button = elements.runnerContinueButton;
		button.disabled = true;
		button.textContent = `Continue in ${secondsLeft}s`;
		runnerBreakTimer = setInterval(() => {
			secondsLeft -= 1;
			if (secondsLeft > 0) {
				button.textContent = `Continue in ${secondsLeft}s`;
				return;
			}
			clearInterval(runnerBreakTimer);
			button.disabled = false;
			button.textContent = 'Continue';
		}, 1000);
	}

	function hideRunnerBreak() {
		clearInterval(runnerBreakTimer);
		runnerBreakTimer = null;
		elements.runnerBreak.hidden = true;
		elements.runnerBreakAd.replaceChildren();
		elements.runnerCanvas.hidden = false;
		setRunnerControlsDisabled(false);
	}

	function endRunnerBreak() {
		if (gameMode !== 'runner' || !runnerState || !runnerState.onBreak) {
			return;
		}
		hideRunnerBreak();
		runnerPlaySeconds = 0;
		runnerState.onBreak = false;
		runnerState.resumeIn = RUNNER_RESUME_SECONDS;
		runnerState.accumulator = 0;
		runnerState.lastFrame = performance.now();
		elements.runnerMessage.textContent = 'Get ready, your run is resuming.';
		resizeRunnerCanvas();
		drawRunner();
		elements.runnerCanvas.focus({ preventScroll: true });
		runnerFrame = window.requestAnimationFrame(animateRunner);
	}

	function resetRunner() {
		runnerState = createRunnerState();
		runnerState.lastFrame = performance.now();
		elements.runnerCoinScore.textContent = '0';
		elements.runnerBrandScore.textContent = '0';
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
		if (gameMode !== 'runner' || !runnerState || runnerState.onBreak || runnerState.resumeIn > 0) {
			return;
		}
		if (runnerState.gameOver) {
			resetRunner();
		}
		const player = runnerState.player;
		if (!player.onGround) {
			if (!player.diving) {
				player.diving = true;
				player.velocityY = Math.max(player.velocityY, RUNNER_DIVE_SPEED);
			} else if (direction === 'up') {
				player.jumpQueuedAt = runnerState.elapsed;
			}
		} else if (direction === 'up' && player.slideUntil <= runnerState.elapsed) {
			jumpRunner(player);
		} else if (direction === 'down') {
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
		runnerSlideHeld = false;
		clearInterval(roundTimer);
		clearTimeout(roundTimeout);
		roundTimer = null;
		roundTimeout = null;
		roundLocked = true;
		setPredictionButtonsDisabled(true);
		elements.marketGame.hidden = true;
		elements.runnerGame.hidden = true;
		hideRunnerBreak();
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
			renderUserStats(stats);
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
		elements.runnerBrandScore = document.getElementById('runnerBrandScore');
		elements.runnerDistance = document.getElementById('runnerDistance');
		elements.runnerMessage = document.getElementById('runnerMessage');
		runnerSprites = {
			btc: createCryptoSprite('/img/bitcoin-btc-logo.png', 'BTC', '#f7931a'),
			eth: createCryptoSprite('/img/ethereum-eth-logo.png', 'ETH', '#627eea'),
			usdt: createCryptoSprite('/img/tether-usdt-logo.png', 'USDT', '#26a17b'),
			spriponzi: createSpriponziSprite(),
			crate: createCrateSprite(),
			branch: createBranchSprite()
		};
		elements.runnerBreak = document.getElementById('runnerBreak');
		elements.runnerBreakAd = document.getElementById('runnerBreakAd');
		elements.runnerContinueButton = document.getElementById('runnerContinueButton');
		elements.runnerJumpButton = document.getElementById('runnerJumpButton');
		elements.runnerSlideButton = document.getElementById('runnerSlideButton');
		elements.runnerContinueButton.addEventListener('click', endRunnerBreak);
		createRunnerBackground();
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
		// Jump on press rather than on release, so the response is immediate.
		elements.runnerJumpButton.addEventListener('pointerdown', event => {
			event.preventDefault();
			runnerAction('up');
		});
		elements.runnerJumpButton.addEventListener('click', event => {
			if (event.detail === 0) {
				runnerAction('up');
			}
		});
		const runnerSlideButton = elements.runnerSlideButton;
		runnerSlideButton.addEventListener('pointerdown', event => {
			event.preventDefault();
			runnerSlideHeld = true;
			runnerSlideButton.setPointerCapture(event.pointerId);
			runnerAction('down');
		});
		['pointerup', 'pointercancel', 'lostpointercapture'].forEach(eventName => {
			runnerSlideButton.addEventListener(eventName, () => {
				runnerSlideHeld = false;
			});
		});
		runnerSlideButton.addEventListener('click', event => {
			if (event.detail === 0) {
				runnerAction('down');
			}
		});
		elements.claimButton.addEventListener('click', claimReward);
		document.getElementById('gamePauseButton').addEventListener('click', () => stopActiveGame());
		document.getElementById('runnerPauseButton').addEventListener('click', () => stopActiveGame());
		document.getElementById('stopArcadeGame').addEventListener('click', stopLegacyGame);
		renderArcadeButtons();
		startDefaultClassicGame();

		document.addEventListener('keydown', event => {
			// During the ad break keys keep their normal behaviour, e.g. to press Continue.
			if (gameMode !== 'runner' || (runnerState && runnerState.onBreak)) {
				return;
			}
			const target = event.target instanceof HTMLElement ? event.target : null;
			if (target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName))) {
				return;
			}
			if (event.key === 'ArrowDown') {
				event.preventDefault();
				if (!runnerSlideHeld) {
					runnerSlideHeld = true;
					runnerAction('down');
				} else if (event.repeat && Date.now() - lastRunnerActivityAt >= 5200) {
					recordRunnerActivity('down');
				}
				return;
			}
			if (event.code === 'Space' || event.key === 'ArrowUp') {
				event.preventDefault();
				if (!event.repeat) {
					runnerAction('up');
				}
			}
		});
		document.addEventListener('keyup', event => {
			if (gameMode !== 'runner' || (runnerState && runnerState.onBreak)) {
				return;
			}
			if (event.key === 'ArrowDown') {
				event.preventDefault();
				runnerSlideHeld = false;
			} else if (event.code === 'Space') {
				// Stops a focused button from also firing, which would cancel the jump with a dive.
				event.preventDefault();
			}
		});
		window.addEventListener('blur', () => {
			runnerSlideHeld = false;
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
