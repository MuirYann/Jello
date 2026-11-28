function SmoothScroll(selector, options) {
	var self = this;
	var links = document.querySelectorAll(selector);
	var duration = (options && options.speed) ? options.speed : 800;

	this.animate = function (targetY) {
		var startY = window.pageYOffset;
		var distance = targetY - startY;
		var startTime = null;

		function step(timestamp) {
			if (startTime === null) {
				startTime = timestamp;
			}
			var progress = Math.min((timestamp - startTime) / duration, 1);
			var eased = 1 - Math.pow(1 - progress, 3);
			window.scrollTo(0, startY + distance * eased);
			if (progress < 1) {
				window.requestAnimationFrame(step);
			}
		}

		window.requestAnimationFrame(step);
	};

	links.forEach(function (link) {
		link.addEventListener("click", function (event) {
			var href = link.getAttribute("href");
			if (!href || href.charAt(0) !== "#" || href.length < 2) {
				return;
			}
			var target = document.querySelector(href);
			if (!target) {
				return;
			}
			event.preventDefault();
			var offset = target.getBoundingClientRect().top + window.pageYOffset;
			self.animate(offset);
		});
	});
}
