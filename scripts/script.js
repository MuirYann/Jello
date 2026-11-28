var scroll = new SmoothScroll('a[href*="#"]', { speed: 1400, speedAsDuration: true });

window.addEventListener("scroll", onScroll, false);
window.addEventListener("resize", onScroll);

function onScroll() {
	var top = this.scrollY;
	var height = this.innerHeight;
	var anim = Math.min(Math.max(top / height, 0), 1);
	var header = document.getElementById("header");
	var preview = document.getElementById("prev");

	if (!header || !preview) {
		return;
	}

	var offset = -height * 0.3 + preview.offsetHeight;
	var prevO = offset - height * 0.8 * anim;

	if (prevO < 0) {
		preview.style.marginTop = -offset + "px";
	} else {
		preview.style.marginTop = prevO - offset + "px";
	}

	var banners = document.getElementsByClassName("banner");
	for (var i = 0; i < banners.length; i++) {
		var block = banners[i].getElementsByClassName("block")[0];
		if (!block) {
			continue;
		}
		var skin = block.getElementsByClassName("skin")[0];
		if (!skin) {
			continue;
		}
		var animSkin = Math.min(Math.max((skin.getBoundingClientRect().top + skin.offsetHeight) / (height + skin.offsetHeight), 0), 1);
		skin.style.backgroundPosition = "0px " + 100 * animSkin + "px";
		banners[i].style.backgroundPosition = "50% " + -500 * animSkin + "px";
	}

	var enterscrolls = document.getElementsByClassName("enterscroll");
	for (var j = 0; j < enterscrolls.length; j++) {
		var element = enterscrolls[j];
		if (element.getBoundingClientRect().top < height * 0.8) {
			element.style.transform = "translateY(0px)";
			element.style.opacity = "1";
		} else {
			element.style.transform = "";
			element.style.opacity = "";
		}
	}
}

onScroll();
