/* Chibi runner drawn on canvas so that every pose can be animated without stretching an image. */
window.SpiriponziRunnerCharacter = (() => {
	'use strict';

	const OUTLINE = '#1c1330';
	const SKIN = '#f6c29a';
	const SKIN_SHADE = '#de9f78';
	const HAIR = '#3f2a20';
	const HAIR_LIGHT = '#7a5039';
	const SHIRT = '#fbf3e4';
	const SHIRT_SHADE = '#ddcfba';
	const STRAP = '#5a3d2b';
	const PANTS = '#5670c4';
	const PANTS_BACK = '#3d5196';
	const SHOE = '#ff7a45';

	function fillAndOutline(context, color) {
		context.fillStyle = color;
		context.fill();
		context.lineWidth = 1.6;
		context.strokeStyle = OUTLINE;
		context.stroke();
	}

	function oval(context, x, y, radiusX, radiusY, color, rotation = 0) {
		context.beginPath();
		context.ellipse(x, y, radiusX, radiusY, rotation, 0, Math.PI * 2);
		context.fillStyle = color;
		context.fill();
	}

	function line(context, points, width, color) {
		context.beginPath();
		context.moveTo(points[0], points[1]);
		context.quadraticCurveTo(points[2], points[3], points[4], points[5]);
		context.lineWidth = width;
		context.strokeStyle = color;
		context.stroke();
	}

	function leg(context, points, color) {
		line(context, points, 9, OUTLINE);
		line(context, points, 6.4, color);
		const x = points[4];
		const y = points[5];
		context.beginPath();
		context.ellipse(x + 2.5, y, 7, 4.2, 0, 0, Math.PI * 2);
		fillAndOutline(context, SHOE);
		oval(context, x + 3, y + 2.4, 5.5, 1.2, '#fff');
	}

	function arm(context, points) {
		line(context, points, 8, OUTLINE);
		line(context, points, 5.6, SHIRT);
		const handX = points[4];
		const handY = points[5];
		context.beginPath();
		context.arc(handX, handY, 3.6, 0, Math.PI * 2);
		fillAndOutline(context, SKIN);
		// Wrist watch
		const watchX = handX - (handX - points[2]) * 0.32;
		const watchY = handY - (handY - points[3]) * 0.32;
		oval(context, watchX, watchY, 2.4, 2.4, OUTLINE);
		oval(context, watchX, watchY, 1, 1, '#55f4ff');
	}

	function torso(context) {
		context.beginPath();
		context.moveTo(-6, -31);
		context.quadraticCurveTo(1, -34, 8, -31);
		context.quadraticCurveTo(12, -22, 10, -11);
		context.quadraticCurveTo(1, -8, -9, -11);
		context.quadraticCurveTo(-11, -23, -6, -31);
		fillAndOutline(context, SHIRT);
		[[-4, -26], [5, -22], [-2, -17], [7, -15], [1, -29]].forEach(([x, y]) => {
			oval(context, x, y, 1.1, 1.1, SHIRT_SHADE);
		});
		line(context, [-4, -31, -5, -21, -4, -11], 2.6, STRAP);
		line(context, [6, -31, 8, -21, 6, -11], 2.6, STRAP);
		line(context, [-8, -11.5, 1, -9.5, 9, -11.5], 2.4, OUTLINE);
	}

	function eye(context, x, y, expression, blinking) {
		if (expression === 'hit') {
			line(context, [x - 2.6, y - 2.6, x, y, x + 2.6, y + 2.6], 1.8, OUTLINE);
			line(context, [x + 2.6, y - 2.6, x, y, x - 2.6, y + 2.6], 1.8, OUTLINE);
			return;
		}
		if (blinking) {
			line(context, [x - 3.4, y, x, y + 2.4, x + 3.4, y], 1.8, OUTLINE);
			return;
		}
		oval(context, x, y, 3.8, 4.8, '#fff');
		oval(context, x + 0.8, y + 0.4, 3, 3.9, '#5b341f');
		oval(context, x + 1, y + 0.6, 1.8, 2.5, '#170d0a');
		oval(context, x + 2, y - 1.4, 1.3, 1.5, '#fff');
		oval(context, x - 0.2, y + 2, 0.6, 0.6, '#fff');
		line(context, [x - 3.8, y - 2.4, x, y - 6, x + 3.8, y - 2.4], 1.4, OUTLINE);
	}

	function head(context, expression, blinking, bounce) {
		// Ear and earring
		context.beginPath();
		context.arc(-15.5, 2, 4.8, 0, Math.PI * 2);
		fillAndOutline(context, SKIN);
		oval(context, -15.5, 2.4, 2, 2.6, SKIN_SHADE);

		context.beginPath();
		context.ellipse(0, 0, 17.5, 17, 0, 0, Math.PI * 2);
		fillAndOutline(context, SKIN);

		context.beginPath();
		context.arc(-15.8, 8.2, 2.2, 0, Math.PI * 2);
		context.lineWidth = 1.4;
		context.strokeStyle = '#ffd66b';
		context.stroke();

		// Styled quiff with short sides
		context.beginPath();
		context.moveTo(-17, 1);
		context.bezierCurveTo(-22, -14, -13, -22 - bounce, -3, -22 - bounce);
		context.bezierCurveTo(3, -30 - bounce, 19, -28 - bounce, 22, -19 - bounce);
		context.bezierCurveTo(19, -20 - bounce, 17, -18, 18, -15);
		context.bezierCurveTo(19, -12, 18, -9, 16.5, -7);
		context.bezierCurveTo(12, -12, 3, -10, -5, -12);
		context.bezierCurveTo(-8, -9, -10, -6, -10, -2);
		context.lineTo(-13, -3);
		context.closePath();
		fillAndOutline(context, HAIR);
		line(context, [-6, -19, 3, -27 - bounce, 16, -23 - bounce], 2, HAIR_LIGHT);
		line(context, [-2, -15, 6, -20, 14, -17], 1.6, HAIR_LIGHT);
		line(context, [-15, -2, -16, -9, -11, -13], 1.2, HAIR_LIGHT);

		const browLift = expression === 'happy' ? -1.4 : 0;
		const browSlant = expression === 'focus' ? 2.2 : 0;
		line(context, [-2, -7 + browLift - browSlant, 1.5, -9 + browLift, 5, -7.4 + browLift + browSlant],
			2.2, HAIR);
		line(context, [9, -7.4 + browLift + browSlant, 12.5, -9 + browLift, 16, -7 + browLift - browSlant],
			2.2, HAIR);

		eye(context, 2, -0.6, expression, blinking);
		eye(context, 12.4, -0.6, expression, blinking);

		oval(context, -4, 6.2, 3.4, 2.2, 'rgba(255, 105, 135, 0.5)');
		oval(context, 15.2, 5.6, 2.2, 1.9, 'rgba(255, 105, 135, 0.5)');
		line(context, [8, 3.4, 10.6, 5.4, 8.2, 6], 1.3, SKIN_SHADE);

		// Mustache, smile and goatee
		line(context, [3.4, 9.4, 6, 6.4, 8.6, 8], 2, HAIR);
		line(context, [8.6, 8, 11.2, 6.4, 13.6, 9], 2, HAIR);
		if (expression === 'happy' || expression === 'hit') {
			oval(context, 8.6, 11, expression === 'hit' ? 2.2 : 3.4, 2.6, '#7b2638');
			if (expression === 'happy') {
				oval(context, 8.8, 12.2, 2, 1, '#ff8b94');
			}
		} else {
			line(context, [5, 10, 8.8, 13.2, 12.4, 9.8], 1.5, '#8f3f3a');
		}
		context.beginPath();
		context.moveTo(4.6, 14.6);
		context.quadraticCurveTo(8.6, 13.4, 12.4, 14);
		context.quadraticCurveTo(9, 19.6, 4.6, 14.6);
		context.fillStyle = HAIR;
		context.fill();
	}

	function placedHead(context, x, y, scale, tilt, expression, blinking, bounce) {
		context.save();
		context.translate(x, y);
		context.rotate(tilt);
		context.scale(scale, scale);
		head(context, expression, blinking, bounce);
		context.restore();
	}

	function drawRunning(context, time, blinking) {
		const phase = time * 15;
		const swing = Math.sin(phase);
		const bob = -Math.abs(Math.cos(phase)) * 2.6;
		const legPoints = offset => {
			const step = Math.sin(phase + offset);
			const lift = Math.max(0, Math.cos(phase + offset)) * 9;
			return [0, -13 + bob, step * 6 + 5, -9 - lift * 0.5, step * 13, -4 - lift];
		};
		leg(context, legPoints(Math.PI), PANTS_BACK);
		context.save();
		context.translate(0, bob);
		arm(context, [-4, -27, -9 + swing * 5, -20, -6 + swing * 12, -19 - swing * 3]);
		context.restore();
		leg(context, legPoints(0), PANTS);
		context.save();
		context.translate(0, bob);
		torso(context);
		placedHead(context, 2, -46, 1, 0.04, 'smile', blinking, Math.sin(phase * 2) * 1.4);
		arm(context, [5, -27, 8 - swing * 5, -18, 9 - swing * 11, -19 + swing * 3]);
		context.restore();
	}

	function drawJumping(context) {
		leg(context, [-2, -13, -10, -8, -13, -7], PANTS_BACK);
		arm(context, [-4, -27, -16, -28, -19, -40]);
		leg(context, [3, -13, 16, -16, 11, -5], PANTS);
		torso(context);
		placedHead(context, 2, -46, 1, -0.08, 'happy', false, 2);
		arm(context, [6, -27, 19, -28, 22, -41]);
	}

	function drawDiving(context) {
		for (const x of [-20, -6, 18]) {
			line(context, [x, -84, x, -78, x, -68], 2.4, 'rgba(85, 244, 255, 0.75)');
		}
		leg(context, [-3, -13, -5, -8, -5, -3], PANTS_BACK);
		arm(context, [-4, -28, -18, -36, -17, -49]);
		leg(context, [3, -13, 6, -8, 5, -2], PANTS);
		torso(context);
		placedHead(context, 2, -46, 1, 0.1, 'focus', false, 4);
		arm(context, [6, -28, 22, -36, 21, -50]);
	}

	function drawSliding(context, time) {
		const puff = (time * 6) % 1;
		for (let index = 0; index < 3; index++) {
			const progress = (puff + index / 3) % 1;
			oval(context, -20 - progress * 22, -4 - progress * 6, 2 + progress * 5, 2 + progress * 4,
				`rgba(190, 215, 255, ${0.55 * (1 - progress)})`);
		}
		leg(context, [-4, -9, 10, -16, 22, -5], PANTS_BACK);
		context.save();
		context.translate(-3, -6);
		context.rotate(-1.05);
		context.translate(0, 12);
		torso(context);
		context.restore();
		leg(context, [-2, -8, 14, -10, 29, -4], PANTS);
		placedHead(context, -15, -21, 0.8, -0.14, 'happy', false, 1);
		arm(context, [-2, -10, 6, -3, 13, -9]);
	}

	/**
	 * Draws the runner facing right. x is the horizontal center and feetY the bottom of the character.
	 * pose is one of 'run', 'jump', 'dive', 'slide' or 'hit'.
	 */
	function draw(context, { x, feetY, pose, time }) {
		context.save();
		context.translate(x, feetY - 3);
		// Sliding stays at its original size so that it visibly fits under the branches.
		const scale = pose === 'slide' ? 1 : 1.2;
		context.scale(scale, scale);
		context.lineCap = 'round';
		context.lineJoin = 'round';
		const blinking = time % 2.8 > 2.66;
		if (pose === 'slide') {
			drawSliding(context, time);
		} else if (pose === 'jump') {
			drawJumping(context);
		} else if (pose === 'dive') {
			drawDiving(context);
		} else if (pose === 'hit') {
			leg(context, [-3, -13, -8, -9, -9, -3], PANTS_BACK);
			arm(context, [-4, -27, -15, -24, -18, -18]);
			leg(context, [3, -13, 8, -9, 9, -3], PANTS);
			torso(context);
			placedHead(context, 0, -45, 1, -0.22, 'hit', false, 0);
			arm(context, [6, -27, 17, -24, 20, -18]);
		} else {
			drawRunning(context, time, blinking);
		}
		context.restore();
	}

	return { draw };
})();
