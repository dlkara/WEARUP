$(function () {

    // 글 [삭제] 버튼
    $("#btnDel").click(function () {
        const writerId = parseInt($("#user").val());
        const loginId = parseInt(logged_id);

        if (writerId !== loginId) {
            alert("본인이 작성한 게시글만 삭제할 수 있습니다.")
            return;
        }

        confirm("삭제하시겠습니까?") && $("form[name='frmDelete']").submit();
    });

    // 현재 글의 id 값
    const id = $("#postId").val().trim();

    // 현재 글의 댓글을 불러온다
    loadComment(id);

    // 댓글 작성 버튼 누르면 댓글 등록 하기.
    $("#btn_comment").click(function () {
        const content = $("#input_comment").val().trim();

        // 검증
        if (!content) {
            alert("댓글을 입력하세요.");
            $("#input_comment").focus();
            return;
        }

        // 로그인 여부 확인
        if (!logged_id) {
            alert("로그인 후 댓글을 작성할 수 있습니다.");
            return;
        }

        // 전달할 parameter 들 준비
        const data = {
            "post_id": id,
            "content": content
        };

        fetch("/comment/write", {
            method: "POST",
            headers: {
                "Content-Type": "application/x-www-form-urlencoded",
                ...csrfHeaders(),
            },
            body: `post_id=${id}&content=${encodeURIComponent(content)}`,
        }).then(readJson)
            .then(data => {
                if (data.status !== "OK") {
                    alert(data.status);
                    return;
                }
                loadComment(id);

                $("#input_comment").val('');
            })
            .catch(showFailure)
        ;

    });

});


// 특정 글(post_id) 의 댓글 목록 읽어오기
function loadComment(post_id) {

    fetch("/comment/list/" + post_id)
        .then(response => response.json())
        .then(data => {
            if (data.status !== "OK") {
                alert(data.status);
                return;
            }

            buildComment(data);   // 댓글 화면 렌더링.

            // ⭐ 댓글 목록을 불러오고 난 뒤에 삭제에 대한 이벤트 리스너를 등록해야 한다
            addDelete();
        })

}


function buildComment(result) {
    $("#cmt_cnt").text(result.count);

    // 댓글이 0개면 별도 메시지 출력 후 함수 종료
    if (result.count === 0) {
        $("#cmt_list").html(`
            <tr class="no-hover">
                <td colspan="3" class="text-center text-secondary no-hover">댓글이 없습니다</td>
            </tr>
        `);
        return;
    }

    // - 사용자가 입력한 값은 HTML로 해석되지 않도록 text()로만 출력
    const rows = result.data.map(comment => {
        const user_id = parseInt(comment.user.id);
        // 작성자 상태 확인
        const isDeleted = comment.user.statusAccount === 'DELETED';
        const username = isDeleted ? '탈퇴한 회원입니다' : comment.user.username;
        const name = isDeleted ? '' : comment.user.name;

        const $content = $("<td>").append($("<span>").text(comment.content.trim()));

        // 삭제 버튼 여부 : 작성자 본인인 경우만 삭제 버튼 보이게 하기.
        // logged_id가 존재하고, 댓글 작성자와 동일한 경우에만 삭제 버튼 표시
        if (logged_id && logged_id === user_id) {
            $content.append(" ", $('<button class="comment-delete-btn" title="삭제"><i class="fa-solid fa-trash-can"></i></button>')
                .attr("data-cmtdel-id", comment.id));
        }

        return $("<tr>").append(
            $("<td>").append($("<span>").append(
                $("<strong>").text(username), "<br>",
                $('<small class="text-secondary">').text(`(${name})`))),
            $content,
            $("<td>").append($("<span>").append($('<small class="text-secondary">').text(comment.regdate)))
        );
    });

    $("#cmt_list").empty().append(rows);

} // end buildComment();


// 댓글 삭제 버튼이 눌렸을 때. 해당 댓글 삭제하는 이벤트를 삭제 버튼에 등록
function addDelete() {
    // 현재 글의 id (댓글 삭제 후에 다시 댓글 목록 불러와야 하기 때문에 필요하다)
    const id = $("input[name='id']").val().trim();

    $("[data-cmtdel-id]").click(function () {
        if (!confirm("댓글을 삭제하시겠습니까?")) return;

        // 로그인 여부 확인
        if (!logged_id) {
            alert("로그인 후 댓글을 삭제할 수 있습니다.");
            return;
        }

        // 삭제할 댓글의 id
        const comment_id = $(this).attr("data-cmtdel-id");

        fetch("/comment/delete", {
            method: "POST",
            headers: {
                "Content-Type": "application/x-www-form-urlencoded",
                ...csrfHeaders(),
            },
            body: `id=${comment_id}`,
        }).then(readJson)
            .then(data => {
                if (data.status !== "OK") {
                    alert(data.status);
                    return;
                }
                // 삭제 후에도 다시 댓글 목록 불러와서 업데이트 해야 함.
                loadComment(id);
            })
            .catch(showFailure);
    });

}

// - 로그인이 풀렸거나 화면이 만료되면 JSON 대신 오류 화면이 옴
function readJson(response) {
    if (!response.ok || response.redirected) throw new Error("HTTP " + response.status);
    return response.json();
}
function showFailure() {
    alert("처리하지 못했습니다. 화면을 새로고침한 뒤 다시 시도해주세요.");
}
