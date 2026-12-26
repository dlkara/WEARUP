function searchAddress() {
	new daum.Postcode({
		oncomplete: function(data) {
			document.getElementById('zipcode').value      = data.zonecode;
			document.getElementById('address').value      = data.address;
			document.getElementById('addressDetail').focus();
		}
	}).open();
}

document.querySelectorAll('[data-search-address]').forEach(button =>
	button.addEventListener('click', searchAddress));
